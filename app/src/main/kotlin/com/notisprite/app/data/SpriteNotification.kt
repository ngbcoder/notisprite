package com.notisprite.app.data

import android.graphics.Bitmap

/**
 * Normalised internal model of one active notification (milestone M2).
 *
 * [key] is the system notification key and is the identity used for
 * bookkeeping/deduplication; [packageName] identifies the notifying app.
 * [icon] is the notifying app's icon decoded once for fallback sprites and
 * later `Palette` tinting (M5), or null if the icon could not be loaded.
 * [title]/[text] are the notification's visible content, kept for empty-content
 * filtering now and tap-to-preview in M8.
 */
data class SpriteNotification(
    val packageName: String,
    val key: String,
    val title: String?,
    val text: String?,
    val icon: Bitmap?,
    val postTime: Long,
)

/** Events emitted to the overlay layer via [com.notisprite.app.managers.NotificationEventBus]. */
sealed interface NotificationEvent {
    /** A new notification appeared, or an active one changed content. */
    data class Posted(
        val notification: SpriteNotification,
    ) : NotificationEvent

    /**
     * A notification was removed. [notification] is the last tracked snapshot
     * when the key was known, otherwise null (key/package are still carried so
     * the overlay can clean up).
     */
    data class Removed(
        val packageName: String,
        val key: String,
        val notification: SpriteNotification?,
    ) : NotificationEvent
}
