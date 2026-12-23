package com.notisprite.app.managers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayConfigTest {
    @Test
    fun defaultsMatchDesignSpriteSize() {
        val config = OverlayConfig()
        assertEquals(6, config.spriteScale) // 6 * 16px = design's 96px sprite
        assertEquals(10_000L, config.alertDurationMs)
        assertEquals("ghost.png", config.defaultSpriteAsset)
        assertEquals(3, config.sideBySideScale)
    }

    @Test
    fun rejectsInvalidConfig() {
        assertThrows(IllegalArgumentException::class.java) { OverlayConfig(spriteScale = 0) }
        assertThrows(IllegalArgumentException::class.java) { OverlayConfig(alertDurationMs = 0) }
        assertThrows(IllegalArgumentException::class.java) { OverlayConfig(alertDurationMs = -1) }
        assertThrows(IllegalArgumentException::class.java) { OverlayConfig(defaultSpriteAsset = " ") }
    }

    @Test
    fun pendingExpiryBoundary() {
        assertFalse(isPendingExpired(postedAtElapsedMs = 1_000L, nowElapsedMs = 10_999L, durationMs = 10_000L))
        assertTrue(isPendingExpired(postedAtElapsedMs = 1_000L, nowElapsedMs = 11_000L, durationMs = 10_000L))
        assertTrue(isPendingExpired(postedAtElapsedMs = 1_000L, nowElapsedMs = 60_000L, durationMs = 10_000L))
    }
}
