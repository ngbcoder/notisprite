package com.notisprite.app.managers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import com.notisprite.app.data.NotificationEvent
import com.notisprite.app.data.SpriteNotification
import com.notisprite.app.data.SpriteRepository
import com.notisprite.app.views.PixelSpriteView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

/** Tuning for [OverlayManager]; validated eagerly so bad settings fail fast (unit-tested). */
data class OverlayConfig(
    val spriteScale: Int = DEFAULT_SPRITE_SCALE,
    val alertDurationMs: Long = DEFAULT_ALERT_DURATION_MS,
    val defaultSpriteAsset: String = DEFAULT_SPRITE_ASSET,
    val sideBySideScale: Int = DEFAULT_SIDE_BY_SIDE_SCALE,
) {
    init {
        require(spriteScale >= 1) { "spriteScale must be >= 1, was $spriteScale" }
        require(alertDurationMs > 0) { "alertDurationMs must be > 0, was $alertDurationMs" }
        require(defaultSpriteAsset.isNotBlank()) { "defaultSpriteAsset must not be blank" }
        require(sideBySideScale >= 1) { "sideBySideScale must be >= 1, was $sideBySideScale" }
    }

    companion object {
        /** 6x a 16x16 sprite = the design's 96px sprite. */
        const val DEFAULT_SPRITE_SCALE = 6
        const val DEFAULT_ALERT_DURATION_MS = 10_000L
        const val DEFAULT_SPRITE_ASSET = "ghost.png"

        /** Micro-sprite scale for side-by-side stacking: half the full-size sprite. */
        const val DEFAULT_SIDE_BY_SIDE_SCALE = 3
    }
}

/** True once a pending (screen-off) alert has outlived its display window. Pure, for tests. */
internal fun isPendingExpired(
    postedAtElapsedMs: Long,
    nowElapsedMs: Long,
    durationMs: Long,
): Boolean = nowElapsedMs - postedAtElapsedMs >= durationMs

/**
 * Attaches/detaches the full-screen sprite overlay (milestones M3/M5).
 *
 * Window-type decision: the design doc's `TYPE_APPLICATION` windows only exist
 * inside an activity's own task, so they can never draw over other apps or a
 * lock screen. This manager therefore uses `TYPE_APPLICATION_OVERLAY`
 * (available since API 26, our minSdk) with `FLAG_SHOW_WHEN_LOCKED` so the
 * sprite can appear over the keyguard. The rejected alternative — a
 * `FLAG_SHOW_WHEN_LOCKED` full-screen activity — would fight the activity
 * lifecycle, steal focus, and still need the overlay permission dance; it
 * stays a fallback if overlays turn out to be blocked over secure keyguards
 * on real devices (see todo.md open questions).
 *
 * Screen-off caveat: a `PARTIAL_WAKE_LOCK` keeps the CPU awake but does not
 * light the display, and Android does not render windows while the panel is
 * truly off. Alerts posted while the screen is off are held as pending and
 * promoted on `ACTION_SCREEN_ON` if still within [alertDurationMs]; see the
 * open question in todo.md.
 *
 * M5: an [AlertQueue] decides what to present (cycle vs side-by-side, with
 * burst debouncing); this manager renders the queue's [AlertDisplay] using
 * sprites from [SpriteMapper], Palette-tinting only the fallback sprite via
 * [PaletteTintCache]. One alert *session* (first shown display until the
 * queue empties or the session timeout fires) is capped at [alertDurationMs].
 */
class OverlayManager(
    context: Context,
    private val config: OverlayConfig = OverlayConfig(),
    alertQueueConfig: AlertQueueConfig = AlertQueueConfig(),
) {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(SensorManager::class.java)
    private val windowManager = appContext.getSystemService(WindowManager::class.java)
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val spriteRepository = SpriteRepository(appContext)
    private val spriteMapper = SpriteMapper(appContext, fallbackAsset = config.defaultSpriteAsset)
    private val handler = Handler(Looper.getMainLooper())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var receiverRegistered = false

    private val overlayContainer =
        LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
        }
    private val displayedSpriteViews = mutableListOf<PixelSpriteView>()

    // FLAG_FULLSCREEN / FLAG_SHOW_WHEN_LOCKED are deprecated in favour of
    // activity APIs, but they remain the mechanism for non-activity windows.
    @Suppress("DEPRECATION")
    private val layoutParams =
        WindowManager
            .LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED,
                // OPAQUE: the window is a pure black canvas, nothing to composite.
                PixelFormat.OPAQUE,
            ).apply {
                gravity = Gravity.CENTER
                windowAnimations = 0
            }

    private val wakeLock =
        powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
        }

    // Starts/stops with overlay attach/detach below. The gate callback runs on
    // the main thread (sensor callbacks without a handler use the main looper).
    private val protectionManager =
        OverlayProtectionManager(
            sensorManager = sensorManager,
            spriteViewsProvider = { displayedSpriteViews.toList() },
            onRenderingGated = { gated -> handleRenderingGated(gated) },
        )

    private val tintCache =
        PaletteTintCache(scope = scope, onTintReady = { packageName -> onTintReady(packageName) })

    private val alertQueue =
        AlertQueue(config = alertQueueConfig, onDisplayChanged = { display -> render(display) })

    private val bitmapCache = mutableMapOf<String, Bitmap>()

    private var attached = false
    private var currentDisplay: AlertDisplay = AlertDisplay.Hidden
    private var pendingDisplay: AlertDisplay? = null
    private var pendingSinceElapsedMs = 0L
    private var sessionActive = false

    /** How long one alert session stays up before auto-dismiss. Changing it reschedules a live session. */
    var alertDurationMs: Long = config.alertDurationMs
        set(value) {
            require(value > 0) { "alertDurationMs must be > 0, was $value" }
            field = value
            if (sessionActive) scheduleSession()
        }

    /** True while the overlay window is actually attached. */
    val isShowing: Boolean get() = attached

    /** True while an alert is waiting for the screen to turn on. */
    val hasPendingAlert: Boolean get() = pendingDisplay != null

    private val sessionRunnable =
        Runnable {
            Timber.d("Alert session timed out; clearing queue")
            alertQueue.clear()
        }

    private val screenReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> handleScreenOff()
                    Intent.ACTION_SCREEN_ON -> handleScreenOn()
                    Intent.ACTION_USER_PRESENT -> hide()
                }
            }
        }

    /** Starts collecting notification events and listening for screen broadcasts. Idempotent. */
    fun start() {
        if (collectJob?.isActive == true) return
        registerScreenReceiver()
        scope.launch { spriteMapper.loadOverrides() }
        collectJob =
            scope.launch {
                NotificationEventBus.events.collect { event -> handleEvent(event) }
            }
    }

    /** Stops collecting, unregisters the receiver, removes the overlay, and frees cached bitmaps. */
    fun stop() {
        collectJob?.cancel()
        collectJob = null
        unregisterScreenReceiver()
        hide()
        tintCache.clear()
        bitmapCache.values.forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
        bitmapCache.clear()
    }

    /**
     * Queues [notification] for presentation (now if the screen is on, pending
     * if it is off). Returns false when the overlay permission is missing, so
     * callers can degrade gracefully instead of crashing in `addView`.
     */
    fun show(notification: SpriteNotification): Boolean = enqueue(notification)

    /** Clears the alert queue; the resulting Hidden display removes the overlay. */
    fun hide() {
        alertQueue.clear()
        hideVisual()
    }

    private fun enqueue(notification: SpriteNotification): Boolean {
        if (!Settings.canDrawOverlays(appContext)) {
            Timber.w("Overlay permission missing; alert not shown for %s", notification.packageName)
            return false
        }
        alertQueue.onPosted(notification)
        return true
    }

    private fun handleEvent(event: NotificationEvent) {
        when (event) {
            is NotificationEvent.Posted -> enqueue(event.notification)
            is NotificationEvent.Removed -> alertQueue.onRemoved(event.key)
        }
    }

    /** Renders one queue decision: attach/update the window, or tear it down. Main thread only. */
    private fun render(display: AlertDisplay) {
        currentDisplay = display
        when (display) {
            AlertDisplay.Hidden -> {
                pendingDisplay = null
                sessionActive = false
                handler.removeCallbacks(sessionRunnable)
                hideVisual()
            }

            is AlertDisplay.Single, is AlertDisplay.SideBySide -> {
                if (powerManager.isInteractive) {
                    pendingDisplay = null
                    present(display)
                } else {
                    if (pendingDisplay == null) pendingSinceElapsedMs = SystemClock.elapsedRealtime()
                    pendingDisplay = display
                    acquireWakeLock()
                    Timber.d("Screen off; holding alert pending")
                }
            }
        }
    }

    private fun present(display: AlertDisplay) {
        if (!sessionActive) {
            sessionActive = true
            scheduleSession()
        }
        acquireWakeLock()
        attachRender(display)
    }

    private fun attachRender(display: AlertDisplay) {
        val (notifications, scale) =
            when (display) {
                is AlertDisplay.Single -> listOf(display.notification) to config.spriteScale
                is AlertDisplay.SideBySide -> display.notifications to config.sideBySideScale
                AlertDisplay.Hidden -> return
            }
        rebuildChildren(notifications, scale)
        if (attached) {
            // New/rotated alert while already up: drift to fresh pixels.
            protectionManager.refreshOffset()
            startBreathing()
            return
        }
        try {
            windowManager.addView(overlayContainer, layoutParams)
            attached = true
            protectionManager.start()
            startBreathing()
            Timber.d("Overlay shown for %s", notifications.joinToString { it.packageName })
        } catch (e: RuntimeException) {
            // BadToken / dead window manager: never leak a half-attached view.
            attached = false
            Timber.w(e, "Failed to attach overlay")
        }
    }

    private fun rebuildChildren(
        notifications: List<SpriteNotification>,
        scale: Int,
    ) {
        overlayContainer.removeAllViews()
        displayedSpriteViews.clear()
        notifications.forEachIndexed { index, notification ->
            val view =
                PixelSpriteView(appContext).apply {
                    spriteScale = scale
                    spriteOffsetX = protectionManager.currentOffsetX
                    spriteOffsetY = protectionManager.currentOffsetY
                    setSprite(resolveBitmap(notification))
                    contentDescription = notification.packageName
                }
            val params =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            if (index > 0) params.marginStart = dpToPx(SIDE_BY_SIDE_SPACING_DP)
            overlayContainer.addView(view, params)
            displayedSpriteViews += view
        }
    }

    private fun resolveBitmap(notification: SpriteNotification): Bitmap? {
        val asset = spriteMapper.resolve(notification.packageName)
        val source = loadAsset(asset) ?: loadAsset(config.defaultSpriteAsset) ?: return null
        if (!spriteMapper.isFallback(notification.packageName)) return source
        // Fallback only: tint with the app icon's palette colour once extracted.
        return tintCache.tintedFallback(source, notification.packageName, notification.icon)
    }

    private fun loadAsset(asset: String): Bitmap? {
        bitmapCache[asset]?.let { return it }
        val bitmap = spriteRepository.loadSprite(asset)
        if (bitmap != null) bitmapCache[asset] = bitmap
        return bitmap
    }

    private fun onTintReady(packageName: String) {
        val displayed =
            when (val display = currentDisplay) {
                is AlertDisplay.Single -> listOf(display.notification)
                is AlertDisplay.SideBySide -> display.notifications
                AlertDisplay.Hidden -> emptyList()
            }
        if (displayed.none { it.packageName == packageName }) return
        // Re-render with the tinted bitmap now cached (pending stays pending).
        val display = pendingDisplay ?: currentDisplay
        if (attached) {
            attachRender(display)
        } else if (pendingDisplay != null) {
            render(display)
        }
    }

    private fun hideVisual() {
        detach()
        handler.removeCallbacks(sessionRunnable)
        sessionActive = false
        releaseWakeLock()
    }

    private fun detach() {
        protectionManager.stop()
        stopBreathing()
        if (attached) {
            try {
                windowManager.removeViewImmediate(overlayContainer)
            } catch (e: IllegalArgumentException) {
                Timber.d(e, "Overlay container was not attached")
            }
            attached = false
        }
        // Reset for the next alert (a gate may have hidden the sprites).
        overlayContainer.visibility = View.VISIBLE
        overlayContainer.removeAllViews()
        displayedSpriteViews.clear()
    }

    /**
     * Proximity gate (M4): covered hides the sprites and stops animation/wake
     * lock; uncovered resumes them. The session timer deliberately keeps
     * running while gated, so a resumed alert only shows its remaining time.
     */
    private fun handleRenderingGated(gated: Boolean) {
        if (!attached) return
        if (gated) {
            overlayContainer.visibility = View.INVISIBLE
            stopBreathing()
            releaseWakeLock()
        } else {
            overlayContainer.visibility = View.VISIBLE
            startBreathing()
            acquireWakeLock()
        }
    }

    private fun startBreathing() {
        displayedSpriteViews.forEach { it.startBreathingAnimation() }
    }

    private fun stopBreathing() {
        displayedSpriteViews.forEach { it.stopBreathingAnimation() }
    }

    private fun handleScreenOff() {
        // The panel is going away (user action or timeout): drop the alert
        // entirely rather than resurrecting it stale on the next wake.
        if (attached || pendingDisplay != null || alertQueue.pendingNotifications().isNotEmpty()) {
            Timber.d("Screen off; dismissing overlay alert")
            hide()
        }
    }

    private fun handleScreenOn() {
        val pending = pendingDisplay ?: return
        if (isPendingExpired(pendingSinceElapsedMs, SystemClock.elapsedRealtime(), alertDurationMs)) {
            Timber.d("Pending alert expired before screen on")
            hide()
            return
        }
        pendingDisplay = null
        present(pending)
    }

    private fun scheduleSession() {
        handler.removeCallbacks(sessionRunnable)
        handler.postDelayed(sessionRunnable, alertDurationMs)
    }

    private fun acquireWakeLock() {
        // Timeout acquire: even if hide() is somehow missed, the CPU lock
        // expires on its own instead of draining the battery.
        wakeLock.acquire(alertDurationMs + WAKE_LOCK_GRACE_MS)
    }

    private fun releaseWakeLock() {
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun dpToPx(dp: Int): Int = (dp * appContext.resources.displayMetrics.density).toInt()

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
        ContextCompat.registerReceiver(
            appContext,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
    }

    private fun unregisterScreenReceiver() {
        if (!receiverRegistered) return
        try {
            appContext.unregisterReceiver(screenReceiver)
        } catch (e: IllegalArgumentException) {
            Timber.d(e, "Screen receiver was not registered")
        }
        receiverRegistered = false
    }

    private companion object {
        const val WAKE_LOCK_TAG = "com.notisprite.app:alert"
        const val WAKE_LOCK_GRACE_MS = 1_000L
        const val SIDE_BY_SIDE_SPACING_DP = 12
    }
}
