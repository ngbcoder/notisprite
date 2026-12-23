package com.notisprite.app.managers

import android.os.Handler
import android.os.Looper
import com.notisprite.app.data.SpriteNotification

/** How multiple pending notifications are presented (milestone M5). */
enum class StackingStrategy {
    /** One full-size sprite at a time, rotating every `cycleIntervalMs`. */
    CYCLE,

    /** All pending notifications at once, as a row of micro-sprites. */
    SIDE_BY_SIDE,
}

/** What the overlay should show right now, as decided by [AlertQueue]. */
sealed interface AlertDisplay {
    data object Hidden : AlertDisplay

    data class Single(
        val notification: SpriteNotification,
    ) : AlertDisplay

    data class SideBySide(
        val notifications: List<SpriteNotification>,
    ) : AlertDisplay
}

data class AlertQueueConfig(
    val strategy: StackingStrategy = StackingStrategy.CYCLE,
    val cycleIntervalMs: Long = DEFAULT_CYCLE_INTERVAL_MS,
    val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    val maxSideBySide: Int = DEFAULT_MAX_SIDE_BY_SIDE,
) {
    init {
        require(cycleIntervalMs > 0) { "cycleIntervalMs must be > 0, was $cycleIntervalMs" }
        require(debounceMs >= 0) { "debounceMs must be >= 0, was $debounceMs" }
        require(maxSideBySide >= 1) { "maxSideBySide must be >= 1, was $maxSideBySide" }
    }

    companion object {
        const val DEFAULT_CYCLE_INTERVAL_MS = 3_000L
        const val DEFAULT_DEBOUNCE_MS = 300L
        const val DEFAULT_MAX_SIDE_BY_SIDE = 5
    }
}

/** Delayed-callback abstraction so the queue is unit-testable without a real looper. */
interface AlertScheduler {
    fun postDelayed(
        runnable: Runnable,
        delayMs: Long,
    )

    fun removeCallbacks(runnable: Runnable)
}

/** Production [AlertScheduler] backed by a main-looper [Handler]. */
class HandlerAlertScheduler(
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : AlertScheduler {
    override fun postDelayed(
        runnable: Runnable,
        delayMs: Long,
    ) {
        handler.postDelayed(runnable, delayMs)
    }

    override fun removeCallbacks(runnable: Runnable) {
        handler.removeCallbacks(runnable)
    }
}

/**
 * Multi-notification queue: stacking, cycling, and burst debounce (M5).
 *
 * Posted notifications join an insertion-ordered pending list (same key
 * updates in place). Presentation changes are debounced over a fixed window
 * ([AlertQueueConfig.debounceMs]) so a burst of posts coalesces into one
 * render instead of flickering; removals publish immediately. In
 * [StackingStrategy.CYCLE] the head notification shows first and rotation
 * advances every `cycleIntervalMs`, wrapping around; in
 * [StackingStrategy.SIDE_BY_SIDE] up to `maxSideBySide` notifications show at
 * once (oldest first — the rest slide in as earlier ones are removed).
 *
 * The queue only decides *what* to show; `OverlayManager` renders it.
 */
class AlertQueue(
    config: AlertQueueConfig = AlertQueueConfig(),
    private val scheduler: AlertScheduler = HandlerAlertScheduler(),
    private val onDisplayChanged: (AlertDisplay) -> Unit,
) {
    var config: AlertQueueConfig = config
        private set

    private val pending = mutableListOf<SpriteNotification>()
    private var currentIndex = 0
    private var debounceScheduled = false
    private var lastDisplay: AlertDisplay = AlertDisplay.Hidden

    private val debounceRunnable =
        Runnable {
            debounceScheduled = false
            publish()
        }

    private val cycleRunnable =
        Runnable {
            if (pending.isEmpty()) {
                publish()
            } else {
                currentIndex = (currentIndex + 1) % pending.size
                publish()
            }
        }

    /** Snapshot of queued notifications in display order. */
    fun pendingNotifications(): List<SpriteNotification> = pending.toList()

    /** The display most recently emitted (or [AlertDisplay.Hidden] initially). */
    fun currentDisplay(): AlertDisplay = lastDisplay

    fun onPosted(notification: SpriteNotification) {
        val existingIndex = pending.indexOfFirst { it.key == notification.key }
        if (existingIndex >= 0) {
            pending[existingIndex] = notification
        } else {
            pending += notification
        }
        if (config.debounceMs == 0L) {
            publish()
        } else if (!debounceScheduled) {
            // Fixed window from the first unpublished post: later posts in the
            // burst coalesce into the same publish instead of extending it.
            debounceScheduled = true
            scheduler.postDelayed(debounceRunnable, config.debounceMs)
        }
    }

    fun onRemoved(key: String) {
        val index = pending.indexOfFirst { it.key == key }
        if (index < 0) return
        pending.removeAt(index)
        when {
            pending.isEmpty() -> currentIndex = 0
            index < currentIndex -> currentIndex--
            currentIndex >= pending.size -> currentIndex = 0
        }
        // Removals are never debounced: a dismissed app's sprite must not flash.
        cancelDebounce()
        publish()
    }

    /** Empties the queue and emits [AlertDisplay.Hidden] if anything was showing. */
    fun clear() {
        pending.clear()
        currentIndex = 0
        cancelDebounce()
        publish()
    }

    /** Applies a new config (M6 settings) and republishes immediately. */
    fun updateConfig(newConfig: AlertQueueConfig) {
        config = newConfig
        cancelDebounce()
        publish()
    }

    private fun cancelDebounce() {
        if (debounceScheduled) {
            scheduler.removeCallbacks(debounceRunnable)
            debounceScheduled = false
        }
    }

    private fun publish() {
        scheduler.removeCallbacks(cycleRunnable)
        val display = computeDisplay()
        if (display is AlertDisplay.Single && pending.size > 1 && config.strategy == StackingStrategy.CYCLE) {
            scheduler.postDelayed(cycleRunnable, config.cycleIntervalMs)
        }
        if (display != lastDisplay) {
            lastDisplay = display
            onDisplayChanged(display)
        }
    }

    private fun computeDisplay(): AlertDisplay =
        when {
            pending.isEmpty() -> {
                AlertDisplay.Hidden
            }

            config.strategy == StackingStrategy.SIDE_BY_SIDE && pending.size > 1 -> {
                AlertDisplay.SideBySide(pending.take(config.maxSideBySide))
            }

            else -> {
                AlertDisplay.Single(pending[currentIndex.coerceIn(0, pending.lastIndex)])
            }
        }
}
