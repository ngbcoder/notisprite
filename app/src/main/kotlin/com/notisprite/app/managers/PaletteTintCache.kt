package com.notisprite.app.managers

import android.graphics.Bitmap
import androidx.palette.graphics.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.roundToInt

/** Relative luminance (0..1) of a packed ARGB [color]. Pure bitwise maths, for tests. */
internal fun relativeLuminance(color: Int): Float {
    val r = (color shr 16 and 0xFF) / 255f
    val g = (color shr 8 and 0xFF) / 255f
    val b = (color and 0xFF) / 255f
    return 0.299f * r + 0.587f * g + 0.114f * b
}

/** Scales one 0..255 channel by [factor], clamped back into range. Pure, for tests. */
internal fun shadeChannel(
    channel: Int,
    factor: Float,
): Int {
    require(channel in 0..255) { "channel must be in 0..255, was $channel" }
    require(factor >= 0f) { "factor must be >= 0, was $factor" }
    return (channel * factor).roundToInt().coerceIn(0, 255)
}

/**
 * Brightness a source pixel contributes to its tint: its luminance, floored so
 * dark-but-opaque source pixels still show the tint colour. Pure, for tests.
 */
internal fun tintFactorFor(sourceColor: Int): Float = 0.2f + 0.8f * relativeLuminance(sourceColor)

/**
 * Tints monochrome fallback sprites with the notifying app's dominant
 * `Palette` colour (milestone M5) and caches the result per package.
 *
 * [tintedFallback] returns the cached tint immediately when ready; on a cache
 * miss it kicks off asynchronous extraction, returns the untinted source for
 * this frame, and invokes [onTintReady] on the main dispatcher once the tint
 * exists so the overlay can re-render. Extraction runs off the main thread;
 * the (small) icon bitmap generated synchronously there never touches UI.
 */
class PaletteTintCache(
    private val scope: CoroutineScope,
    private val onTintReady: (packageName: String) -> Unit,
) {
    private val cache = mutableMapOf<String, Bitmap>()
    private val inFlight = mutableSetOf<String>()
    private val misses = mutableSetOf<String>()

    fun tintedFallback(
        source: Bitmap,
        packageName: String,
        icon: Bitmap?,
    ): Bitmap {
        cache[packageName]?.let { return it }
        if (icon != null && packageName !in inFlight && packageName !in misses) {
            inFlight += packageName
            scope.launch(Dispatchers.Default) {
                val color = dominantColor(icon)
                withContext(Dispatchers.Main.immediate) {
                    inFlight -= packageName
                    if (color == null) {
                        misses += packageName
                        Timber.d("No palette colour for %s; keeping untinted fallback", packageName)
                    } else {
                        val tinted = tintBitmap(source, color)
                        cache[packageName] = tinted
                        Timber.d("Tinted fallback for %s with #%06X", packageName, color and 0xFFFFFF)
                        onTintReady(packageName)
                    }
                }
            }
        }
        return source
    }

    /** Recycles every cached tinted bitmap. Call when the owner stops. */
    fun clear() {
        cache.values.forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
        cache.clear()
        inFlight.clear()
        misses.clear()
    }

    private fun dominantColor(icon: Bitmap): Int? {
        val palette = Palette.from(icon).generate()
        val swatch = palette.dominantSwatch ?: palette.vibrantSwatch ?: palette.mutedSwatch
        return swatch?.rgb
    }

    companion object {
        /**
         * Returns a copy of [source] recoloured by [tintColor]: each pixel's
         * alpha is preserved and its brightness (see [tintFactorFor]) scales
         * the tint, so shading in monochrome art becomes shading in the tint.
         */
        fun tintBitmap(
            source: Bitmap,
            tintColor: Int,
        ): Bitmap {
            val width = source.width
            val height = source.height
            val pixels = IntArray(width * height)
            source.getPixels(pixels, 0, width, 0, 0, width, height)
            val tintR = tintColor shr 16 and 0xFF
            val tintG = tintColor shr 8 and 0xFF
            val tintB = tintColor and 0xFF
            for (i in pixels.indices) {
                val pixel = pixels[i]
                val alpha = pixel shr 24 and 0xFF
                if (alpha == 0) {
                    pixels[i] = 0
                    continue
                }
                val factor = tintFactorFor(pixel)
                pixels[i] =
                    alpha shl 24 or
                    (shadeChannel(tintR, factor) shl 16) or
                    (shadeChannel(tintG, factor) shl 8) or
                    shadeChannel(tintB, factor)
            }
            val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            result.setPixels(pixels, 0, width, 0, 0, width, height)
            return result
        }
    }
}
