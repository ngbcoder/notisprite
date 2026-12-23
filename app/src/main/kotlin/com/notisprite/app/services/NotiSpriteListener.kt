package com.notisprite.app.services

import android.app.Notification
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.notisprite.app.data.NotificationEvent
import com.notisprite.app.data.SpriteNotification
import com.notisprite.app.managers.ActiveNotificationTracker
import com.notisprite.app.managers.NotificationEventBus
import com.notisprite.app.managers.NotificationFilter
import com.notisprite.app.managers.NotificationFilterConfig
import com.notisprite.app.managers.NotificationFilterInput
import com.notisprite.app.managers.OverlayManager
import com.notisprite.app.managers.PostedOutcome
import timber.log.Timber

/**
 * Entry point for system notification events (milestone M2).
 *
 * Normalises each posted notification into a [SpriteNotification], filters out
 * ongoing/group-summary/own-app/empty notifications and deny-listed packages,
 * tracks what is active, and forwards changes to the overlay layer through
 * [NotificationEventBus]. Exact re-posts of an already-active key are treated
 * as duplicates and emit nothing.
 */
class NotiSpriteListener : NotificationListenerService() {
    private val tracker = ActiveNotificationTracker()

    // Allow/deny lists are empty in M2 (allow all but own app); M5/M6 persist user choices.
    private val filter by lazy {
        NotificationFilter(NotificationFilterConfig(ownPackageName = packageName))
    }

    private val iconCache = mutableMapOf<String, Bitmap?>()

    private lateinit var overlayManager: OverlayManager

    override fun onCreate() {
        super.onCreate()
        // The overlay presentation lives and dies with this service: start()
        // collects alert events, stop() removes the window and receiver.
        overlayManager = OverlayManager(applicationContext)
        overlayManager.start()
    }

    override fun onDestroy() {
        if (::overlayManager.isInitialized) overlayManager.stop()
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        // Reseed bookkeeping from the system so removal/dedup state matches reality
        // after a (re)bind. Seeding is silent: these notifications already posted
        // before we connected and must not re-alert.
        val seeded =
            activeNotifications
                .orEmpty()
                .mapNotNull { sbn -> toSpriteNotification(sbn, lenient = true) }
        tracker.seed(seeded)
        Timber.i("Notification listener connected (active=%d, tracked=%d)", activeNotifications?.size ?: 0, seeded.size)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // Nothing can be tracked while unbound; tell the overlay to clean up.
        tracker.activeNotifications().forEach { tracked ->
            NotificationEventBus.tryEmit(NotificationEvent.Removed(tracked.packageName, tracked.key, tracked))
        }
        tracker.clear()
        Timber.w("Notification listener disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        val sprite = toSpriteNotification(notification, lenient = false)
        if (sprite == null) {
            // Filtered out. If it was previously tracked, it no longer qualifies
            // (e.g. became ongoing), so remove it; never-tracked keys stay silent.
            removeTracked(notification.key, notification.packageName, emitIfUntracked = false)
            return
        }
        when (tracker.onPosted(sprite)) {
            PostedOutcome.ADDED, PostedOutcome.UPDATED -> {
                NotificationEventBus.tryEmit(NotificationEvent.Posted(sprite))
                Timber.d("Notification posted: pkg=%s key=%s", sprite.packageName, sprite.key)
            }

            PostedOutcome.DUPLICATE_IGNORED -> {
                Timber.d("Duplicate notification ignored: pkg=%s key=%s", sprite.packageName, sprite.key)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        removeTracked(notification.key, notification.packageName)
        Timber.d("Notification removed: pkg=%s key=%s", notification.packageName, notification.key)
    }

    private fun removeTracked(
        key: String,
        packageName: String,
        emitIfUntracked: Boolean = true,
    ) {
        val removed = tracker.onRemoved(key)
        if (removed != null || emitIfUntracked) {
            NotificationEventBus.tryEmit(NotificationEvent.Removed(packageName, key, removed))
        }
    }

    /**
     * Converts a system notification to the internal model, or returns null when
     * the filter rejects it. With [lenient] false (live posts) a rejection is
     * logged; seeding uses the same rules silently via the caller's log line.
     */
    private fun toSpriteNotification(
        sbn: StatusBarNotification,
        lenient: Boolean,
    ): SpriteNotification? {
        val systemNotification = sbn.notification
        val extras = systemNotification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text =
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()

        val input =
            NotificationFilterInput(
                packageName = sbn.packageName,
                isOngoing = sbn.isOngoing,
                isGroupSummary = systemNotification.flags and Notification.FLAG_GROUP_SUMMARY != 0,
                title = title,
                text = text,
            )
        val rejection = filter.rejectionReason(input)
        if (rejection != null) {
            if (!lenient) {
                Timber.d("Notification filtered (%s): pkg=%s key=%s", rejection, sbn.packageName, sbn.key)
            }
            return null
        }
        return SpriteNotification(
            packageName = sbn.packageName,
            key = sbn.key,
            title = title,
            text = text,
            icon = appIcon(sbn.packageName),
            postTime = sbn.postTime,
        )
    }

    /** The notifying app's icon as a bitmap (cached per package), or null if unavailable. */
    private fun appIcon(packageName: String): Bitmap? {
        synchronized(iconCache) {
            if (packageName in iconCache) return iconCache[packageName]
            val bitmap =
                try {
                    val drawable = packageManager.getApplicationIcon(packageName)
                    drawable.toBitmap()
                } catch (e: PackageManager.NameNotFoundException) {
                    Timber.w("No app icon for package: %s", packageName)
                    null
                }
            iconCache[packageName] = bitmap
            return bitmap
        }
    }

    private fun Drawable.toBitmap(): Bitmap {
        if (this is BitmapDrawable && bitmap != null) return bitmap
        val width = intrinsicWidth.coerceAtLeast(1)
        val height = intrinsicHeight.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        setBounds(0, 0, width, height)
        draw(canvas)
        return bitmap
    }
}
