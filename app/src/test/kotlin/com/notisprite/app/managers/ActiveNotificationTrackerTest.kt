package com.notisprite.app.managers

import com.notisprite.app.data.SpriteNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveNotificationTrackerTest {
    private val tracker = ActiveNotificationTracker()

    private fun notification(
        key: String = "key-1",
        packageName: String = "com.chat.app",
        title: String? = "Hello",
        text: String? = "You have a message",
        postTime: Long = 1_000L,
    ) = SpriteNotification(
        packageName = packageName,
        key = key,
        title = title,
        text = text,
        icon = null,
        postTime = postTime,
    )

    @Test
    fun addedThenDuplicatePostIsIgnored() {
        assertEquals(PostedOutcome.ADDED, tracker.onPosted(notification()))
        assertEquals(PostedOutcome.DUPLICATE_IGNORED, tracker.onPosted(notification()))
        assertEquals(1, tracker.activeNotifications().size)
    }

    @Test
    fun changedContentIsAnUpdateNotDuplicate() {
        tracker.onPosted(notification())
        assertEquals(
            PostedOutcome.UPDATED,
            tracker.onPosted(notification(text = "Edited message")),
        )
        assertEquals("Edited message", tracker.get("key-1")?.text)
        assertEquals(1, tracker.activeNotifications().size)
    }

    @Test
    fun distinctKeysAreTrackedSeparately() {
        tracker.onPosted(notification(key = "key-1"))
        tracker.onPosted(notification(key = "key-2", packageName = "com.mail.app"))
        assertEquals(listOf("key-1", "key-2"), tracker.activeNotifications().map { it.key })
        assertTrue(tracker.contains("key-2"))
    }

    @Test
    fun removalReturnsSnapshotOnce() {
        tracker.onPosted(notification())
        assertEquals("key-1", tracker.onRemoved("key-1")?.key)
        assertFalse(tracker.contains("key-1"))
        assertNull(tracker.onRemoved("key-1"))
    }

    @Test
    fun seedReplacesBookkeepingAndClearEmpties() {
        tracker.onPosted(notification(key = "old"))
        tracker.seed(listOf(notification(key = "seeded")))
        assertFalse(tracker.contains("old"))
        assertTrue(tracker.contains("seeded"))

        tracker.clear()
        assertTrue(tracker.activeNotifications().isEmpty())
    }
}
