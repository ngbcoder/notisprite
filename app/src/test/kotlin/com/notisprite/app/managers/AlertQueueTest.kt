package com.notisprite.app.managers

import com.notisprite.app.data.SpriteNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Manual-clock [AlertScheduler]: tasks run only when [advanceBy] passes their deadline. */
private class FakeScheduler : AlertScheduler {
    private data class Task(
        val runnable: Runnable,
        val runAtMs: Long,
        val sequence: Long,
    )

    private val tasks = mutableListOf<Task>()
    private var nextSequence = 0L

    var nowMs: Long = 0L
        private set

    override fun postDelayed(
        runnable: Runnable,
        delayMs: Long,
    ) {
        tasks += Task(runnable, nowMs + delayMs, nextSequence++)
    }

    override fun removeCallbacks(runnable: Runnable) {
        tasks.removeAll { it.runnable === runnable }
    }

    fun advanceBy(ms: Long) {
        val target = nowMs + ms
        while (true) {
            val due = tasks.filter { it.runAtMs <= target }.minByOrNull { it.runAtMs } ?: break
            tasks -= due
            nowMs = due.runAtMs
            due.runnable.run()
        }
        nowMs = target
    }
}

class AlertQueueTest {
    private fun notification(
        key: String,
        text: String? = "body",
    ) = SpriteNotification(
        packageName = "com.chat.app",
        key = key,
        title = "Title $key",
        text = text,
        icon = null,
        postTime = 1_000L,
    )

    private fun keys(display: AlertDisplay): List<String> =
        when (display) {
            AlertDisplay.Hidden -> emptyList()
            is AlertDisplay.Single -> listOf(display.notification.key)
            is AlertDisplay.SideBySide -> display.notifications.map { it.key }
        }

    @Test
    fun burstPostsCoalesceIntoSinglePublishAfterDebounce() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue = AlertQueue(scheduler = scheduler, onDisplayChanged = emitted::add)

        queue.onPosted(notification("a"))
        queue.onPosted(notification("b"))
        queue.onPosted(notification("c"))
        assertTrue(emitted.isEmpty())

        scheduler.advanceBy(300)
        assertEquals(1, emitted.size)
        assertEquals(listOf("a"), keys(emitted.single()))
        assertEquals(listOf("a", "b", "c"), queue.pendingNotifications().map { it.key })
    }

    @Test
    fun cycleRotatesThroughPendingAndWraps() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue = AlertQueue(scheduler = scheduler, onDisplayChanged = emitted::add)

        queue.onPosted(notification("a"))
        queue.onPosted(notification("b"))
        queue.onPosted(notification("c"))
        scheduler.advanceBy(300) // debounce publish: a
        scheduler.advanceBy(3_000) // cycle: b
        scheduler.advanceBy(3_000) // cycle: c
        scheduler.advanceBy(3_000) // wrap: a

        assertEquals(
            listOf(listOf("a"), listOf("b"), listOf("c"), listOf("a")),
            emitted.map { keys(it) },
        )
    }

    @Test
    fun removingCurrentAdvancesAndRemovingLastHides() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue = AlertQueue(scheduler = scheduler, onDisplayChanged = emitted::add)

        queue.onPosted(notification("a"))
        queue.onPosted(notification("b"))
        scheduler.advanceBy(300)

        queue.onRemoved("a") // immediate, no debounce wait
        assertEquals(listOf("b"), keys(emitted.last()))

        queue.onRemoved("b")
        assertEquals(AlertDisplay.Hidden, emitted.last())
        assertTrue(queue.pendingNotifications().isEmpty())
    }

    @Test
    fun removingUnknownKeyEmitsNothing() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue = AlertQueue(scheduler = scheduler, onDisplayChanged = emitted::add)

        queue.onPosted(notification("a"))
        scheduler.advanceBy(300)
        val count = emitted.size

        queue.onRemoved("nope")
        assertEquals(count, emitted.size)
    }

    @Test
    fun repostingSameKeyUpdatesInPlaceWithoutDuplicating() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue = AlertQueue(scheduler = scheduler, onDisplayChanged = emitted::add)

        queue.onPosted(notification("a", text = "first"))
        scheduler.advanceBy(300)
        queue.onPosted(notification("a", text = "edited"))
        scheduler.advanceBy(300)

        assertEquals(1, queue.pendingNotifications().size)
        val single = emitted.last() as AlertDisplay.Single
        assertEquals("edited", single.notification.text)
    }

    @Test
    fun sideBySideShowsAllPendingUpToCap() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue =
            AlertQueue(
                config = AlertQueueConfig(strategy = StackingStrategy.SIDE_BY_SIDE, maxSideBySide = 2),
                scheduler = scheduler,
                onDisplayChanged = emitted::add,
            )

        queue.onPosted(notification("a"))
        queue.onPosted(notification("b"))
        queue.onPosted(notification("c"))
        scheduler.advanceBy(300)
        assertEquals(listOf("a", "b"), keys(emitted.last()))

        queue.onRemoved("a") // c slides into the row
        assertEquals(listOf("b", "c"), keys(emitted.last()))
    }

    @Test
    fun clearHidesAndCancelsPendingCycle() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue = AlertQueue(scheduler = scheduler, onDisplayChanged = emitted::add)

        queue.onPosted(notification("a"))
        queue.onPosted(notification("b"))
        scheduler.advanceBy(300)

        queue.clear()
        assertEquals(AlertDisplay.Hidden, emitted.last())

        val count = emitted.size
        scheduler.advanceBy(10_000) // the cancelled cycle must not resurrect anything
        assertEquals(count, emitted.size)
    }

    @Test
    fun updateConfigToSideBySideRepublishesImmediately() {
        val scheduler = FakeScheduler()
        val emitted = mutableListOf<AlertDisplay>()
        val queue = AlertQueue(scheduler = scheduler, onDisplayChanged = emitted::add)

        queue.onPosted(notification("a"))
        queue.onPosted(notification("b"))
        scheduler.advanceBy(300)
        assertTrue(emitted.last() is AlertDisplay.Single)

        queue.updateConfig(AlertQueueConfig(strategy = StackingStrategy.SIDE_BY_SIDE))
        assertEquals(listOf("a", "b"), keys(emitted.last()))
    }
}
