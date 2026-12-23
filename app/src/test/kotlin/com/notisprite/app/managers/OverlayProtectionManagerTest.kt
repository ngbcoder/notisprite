package com.notisprite.app.managers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OverlayProtectionManagerTest {
    @Test
    fun burnInOffsetsStayWithinClampRange() {
        val random = Random(SEED)
        repeat(1_000) {
            val offset = nextBurnInOffset(random)
            assertTrue("offset $offset out of ±5px range", offset in -5..5)
        }
    }

    @Test
    fun burnInOffsetsAreDeterministicForSeededRandom() {
        val first = Random(SEED)
        val second = Random(SEED)
        repeat(100) {
            assertEquals(nextBurnInOffset(first), nextBurnInOffset(second))
        }
    }

    @Test
    fun burnInOffsetHonoursCustomMaxAndRejectsNegative() {
        val random = Random(SEED)
        repeat(100) {
            assertTrue(nextBurnInOffset(random, maxOffsetPx = 2) in -2..2)
        }
        assertEquals(0, nextBurnInOffset(Random(SEED), maxOffsetPx = 0))
        assertThrows(IllegalArgumentException::class.java) {
            nextBurnInOffset(Random(SEED), maxOffsetPx = -1)
        }
    }

    @Test
    fun protectionConstantsMatchSpec() {
        assertEquals(5, OverlayProtectionManager.MAX_OFFSET_PX)
        assertEquals(60_000L, OverlayProtectionManager.SHIFT_INTERVAL_MS)
    }

    private companion object {
        const val SEED = 42
    }
}
