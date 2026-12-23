package com.notisprite.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import timber.log.Timber

/** A bundled sprite decoded at its native pixel size, with its asset name. */
data class LoadedSprite(
    val name: String,
    val bitmap: Bitmap,
)

/**
 * Loads bundled pixel sprites from `assets/sprites/` (milestone M1).
 *
 * Bitmaps are decoded at native resolution: [BitmapFactory.Options.inScaled] is
 * false and no `createScaledBitmap` pre-scaling is ever applied, so the source
 * pixels stay exactly 16x16 / 24x24 and [com.notisprite.app.views.PixelSpriteView]
 * can upscale them with nearest-neighbour filtering at draw time.
 */
class SpriteRepository(
    private val appContext: Context,
) {
    private val assetManager get() = appContext.assets

    /** Sorted asset file names under `assets/sprites/` (PNGs only). */
    fun listSpriteNames(): List<String> =
        assetManager
            .list(SPRITE_DIR)
            ?.filter { it.endsWith(PNG_EXTENSION, ignoreCase = true) }
            ?.sorted()
            .orEmpty()

    /** Decodes one sprite by asset file name, or null if it cannot be decoded. */
    fun loadSprite(name: String): Bitmap? {
        val options =
            BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
        return assetManager.open("$SPRITE_DIR/$name").use { input ->
            BitmapFactory.decodeStream(input, null, options)
        } ?: run {
            Timber.w("Could not decode sprite asset: %s", name)
            null
        }
    }

    /** Loads every bundled sprite, skipping any that fail to decode. */
    fun loadSprites(): List<LoadedSprite> =
        listSpriteNames().mapNotNull { name ->
            loadSprite(name)?.let { bitmap -> LoadedSprite(name, bitmap) }
        }

    companion object {
        const val SPRITE_DIR = "sprites"
        private const val PNG_EXTENSION = ".png"
    }
}
