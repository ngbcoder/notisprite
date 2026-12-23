package com.notisprite.app.managers

import com.notisprite.app.data.SpriteNotification

/** Outcome of tracking a posted notification. */
enum class PostedOutcome {
    /** Key was not tracked before. */
    ADDED,

    /** Key was tracked but its content changed. */
    UPDATED,

    /** Key and content are unchanged; the post is a duplicate and emits nothing. */
    DUPLICATE_IGNORED,
}

/**
 * Bookkeeping of currently active sprite notifications, keyed by
 * [SpriteNotification.key] (milestone M2).
 *
 * The system re-posts the same key whenever a notification is updated, so
 * [onPosted] suppresses exact re-posts (same package/title/text/post time) to
 * keep the overlay from flickering or double-alerting on duplicates.
 */
class ActiveNotificationTracker {
    private val active = LinkedHashMap<String, SpriteNotification>()

    /** Snapshot of tracked notifications in insertion order. */
    @Synchronized
    fun activeNotifications(): List<SpriteNotification> = active.values.toList()

    @Synchronized
    fun get(key: String): SpriteNotification? = active[key]

    @Synchronized
    fun contains(key: String): Boolean = key in active

    @Synchronized
    fun onPosted(notification: SpriteNotification): PostedOutcome {
        val existing = active[notification.key]
        if (existing != null && sameContent(existing, notification)) {
            return PostedOutcome.DUPLICATE_IGNORED
        }
        active[notification.key] = notification
        return if (existing == null) PostedOutcome.ADDED else PostedOutcome.UPDATED
    }

    /** Removes and returns the snapshot for [key], or null if it was not tracked. */
    @Synchronized
    fun onRemoved(key: String): SpriteNotification? = active.remove(key)

    /** Replaces all bookkeeping (used to reseed from the system on (re)connect). */
    @Synchronized
    fun seed(notifications: List<SpriteNotification>) {
        active.clear()
        notifications.forEach { notification -> active[notification.key] = notification }
    }

    @Synchronized
    fun clear() {
        active.clear()
    }

    private fun sameContent(
        a: SpriteNotification,
        b: SpriteNotification,
    ): Boolean =
        a.packageName == b.packageName &&
            a.title == b.title &&
            a.text == b.text &&
            a.postTime == b.postTime
}
