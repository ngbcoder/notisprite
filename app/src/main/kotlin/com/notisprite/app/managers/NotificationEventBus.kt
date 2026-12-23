package com.notisprite.app.managers

import com.notisprite.app.data.NotificationEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Process-wide channel from `NotiSpriteListener` to the overlay layer (M3).
 *
 * A singleton because the listener service can be destroyed/recreated by the
 * system while collectors (the overlay) outlive it. Events are buffered so a
 * burst of notifications never blocks the listener callbacks; with no
 * collector attached, events are simply dropped (the tracker in the listener
 * remains the source of truth for what is active).
 */
object NotificationEventBus {
    private val _events =
        MutableSharedFlow<NotificationEvent>(
            replay = 0,
            extraBufferCapacity = EXTRA_BUFFER_CAPACITY,
        )

    val events: SharedFlow<NotificationEvent> = _events.asSharedFlow()

    /** Non-blocking publish; returns false only if the buffer is somehow full. */
    fun tryEmit(event: NotificationEvent): Boolean = _events.tryEmit(event)

    private const val EXTRA_BUFFER_CAPACITY = 64
}
