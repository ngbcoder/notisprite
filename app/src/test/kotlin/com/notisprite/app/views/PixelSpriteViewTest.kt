package com.notisprite.app.views

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PixelSpriteViewTest {
    @Test
    fun displaySize_scalesNativeSpriteSizes() {
        assertEquals(16, PixelSpriteView.displaySizePx(16, scale = 1))
        assertEquals(64, PixelSpriteView.displaySizePx(16, scale = 4))
        assertEquals(24, PixelSpriteView.displaySizePx(24, scale = 1))
        assertEquals(96, PixelSpriteView.displaySizePx(24, scale = 4))
    }

    @Test
    fun clampedOffset_keepsSpriteInsideContent() {
        // 96px sprite in a 1080px-wide view: ±5 passes through untouched.
        assertEquals(5, PixelSpriteView.clampedOffset(5, contentSize = 1080, displaySize = 96))
        assertEquals(-5, PixelSpriteView.clampedOffset(-5, contentSize = 1080, displaySize = 96))
        assertEquals(0, PixelSpriteView.clampedOffset(0, contentSize = 1080, displaySize = 96))
        // Oversized offsets clamp to the available slack on each side.
        assertEquals(12, PixelSpriteView.clampedOffset(100, contentSize = 120, displaySize = 96))
        assertEquals(-12, PixelSpriteView.clampedOffset(-100, contentSize = 120, displaySize = 96))
        // Sprite filling/exceeding the view cannot be offset at all.
        assertEquals(0, PixelSpriteView.clampedOffset(5, contentSize = 96, displaySize = 96))
        assertEquals(0, PixelSpriteView.clampedOffset(5, contentSize = 64, displaySize = 96))
    }

    @Test
    fun displaySize_rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException::class.java) {
            PixelSpriteView.displaySizePx(16, scale = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PixelSpriteView.displaySizePx(-1, scale = 4)
        }
    }
}
