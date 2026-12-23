package com.notisprite.app.managers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTintCacheTest {
    @Test
    fun luminanceOfExtremesAndPrimaries() {
        assertEquals(0f, relativeLuminance(0xFF000000.toInt()), 0.001f)
        assertEquals(1f, relativeLuminance(0xFFFFFFFF.toInt()), 0.001f)
        // Pure green dominates luminance; pure blue contributes least.
        val green = relativeLuminance(0xFF00FF00.toInt())
        val red = relativeLuminance(0xFFFF0000.toInt())
        val blue = relativeLuminance(0xFF0000FF.toInt())
        assertTrue(green > red && red > blue)
    }

    @Test
    fun tintFactorFloorsDarkPixelsAndCapsBrightness() {
        assertEquals(0.2f, tintFactorFor(0xFF000000.toInt()), 0.001f)
        assertEquals(1f, tintFactorFor(0xFFFFFFFF.toInt()), 0.001f)
        val mid = tintFactorFor(0xFF808080.toInt())
        assertTrue(mid in 0.2f..1f)
    }

    @Test
    fun shadeChannelScalesAndClamps() {
        assertEquals(0, shadeChannel(200, factor = 0f))
        assertEquals(100, shadeChannel(200, factor = 0.5f))
        assertEquals(255, shadeChannel(200, factor = 2f))
    }
}
