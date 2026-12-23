package com.notisprite.app.managers

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpriteMapperTest {
    @Test
    fun builtinDefaultsResolveKnownPackages() {
        val mapper = SpriteMapper()
        assertEquals("envelope.png", mapper.resolve("com.google.android.gm"))
        assertEquals("envelope.png", mapper.resolve("com.microsoft.office.outlook"))
        assertEquals("chat.png", mapper.resolve("com.whatsapp"))
        assertEquals("chat.png", mapper.resolve("com.google.android.apps.messaging"))
        assertEquals("bell.png", mapper.resolve("com.google.android.dialer"))
        assertEquals("star.png", mapper.resolve("com.google.android.youtube"))
    }

    @Test
    fun unknownPackagesFallBack() {
        val mapper = SpriteMapper()
        assertEquals(SpriteMapper.FALLBACK_ASSET, mapper.resolve("com.unknown.app"))
        assertTrue(mapper.isFallback("com.unknown.app"))
        assertFalse(mapper.isFallback("com.whatsapp"))
    }

    @Test
    fun userOverrideWinsOverBuiltinAndFallback() {
        val mapper =
            SpriteMapper(
                initialOverrides =
                    mapOf(
                        "com.whatsapp" to "star.png",
                        "com.unknown.app" to "heart.png",
                    ),
            )
        assertEquals("star.png", mapper.resolve("com.whatsapp"))
        assertEquals("heart.png", mapper.resolve("com.unknown.app"))
        assertFalse(mapper.isFallback("com.unknown.app"))
    }

    @Test
    fun setOverrideUpdatesResolutionWithoutContext() =
        runBlocking {
            val mapper = SpriteMapper()
            mapper.setOverride("com.unknown.app", "bell.png")
            assertEquals("bell.png", mapper.resolve("com.unknown.app"))
            assertEquals(mapOf("com.unknown.app" to "bell.png"), mapper.userOverrides())
        }

    @Test
    fun overridesEncodeDecodeRoundTrip() {
        val overrides = mapOf("com.a.app" to "chat.png", "com.b.app" to "star.png")
        assertEquals(overrides, decodeOverrides(encodeOverrides(overrides)))
        assertEquals(emptyMap<String, String>(), decodeOverrides(encodeOverrides(emptyMap())))
    }

    @Test
    fun decodeSkipsMalformedAndBlankEntries() {
        assertEquals(emptyMap<String, String>(), decodeOverrides(null))
        assertEquals(emptyMap<String, String>(), decodeOverrides(""))
        assertEquals(emptyMap<String, String>(), decodeOverrides("  "))
        assertEquals(
            mapOf("com.a.app" to "chat.png"),
            decodeOverrides("garbage;com.a.app=chat.png;=noname;com.b.app=; = spaced.png "),
        )
    }
}
