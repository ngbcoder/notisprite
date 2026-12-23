package com.notisprite.app.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.notisprite.app.R
import com.notisprite.app.data.LoadedSprite
import com.notisprite.app.data.SpriteRepository
import com.notisprite.app.databinding.ActivitySpritePreviewBinding
import com.notisprite.app.views.PixelSpriteView
import timber.log.Timber

/**
 * M1 debug screen: every bundled sprite rendered at 1x and 4x on true black,
 * so hard pixel edges (no anti-aliasing / bilinear blur) can be verified by eye.
 */
class SpritePreviewActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySpritePreviewBinding
    private var loadedSprites: List<LoadedSprite> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySpritePreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        loadedSprites = SpriteRepository(applicationContext).loadSprites()
        Timber.i("Sprite preview: %d bundled sprites", loadedSprites.size)

        if (loadedSprites.isEmpty()) {
            binding.spriteContainer.addView(messageView(getString(R.string.sprite_preview_empty)))
        } else {
            loadedSprites.forEach { sprite -> binding.spriteContainer.addView(spriteRow(sprite)) }
        }
    }

    override fun onDestroy() {
        loadedSprites.forEach { sprite ->
            if (!sprite.bitmap.isRecycled) sprite.bitmap.recycle()
        }
        super.onDestroy()
    }

    private fun spriteRow(sprite: LoadedSprite): LinearLayout {
        val row =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams =
                    LinearLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).withTopMargin(24)
            }
        row.addView(labelView(entryLabel(sprite)))
        val cells =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }
        cells.addView(spriteCell(sprite, scale = 1))
        cells.addView(spriteCell(sprite, scale = 4))
        row.addView(cells)
        return row
    }

    private fun spriteCell(
        sprite: LoadedSprite,
        scale: Int,
    ): LinearLayout {
        val cell =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams =
                    LinearLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).withRightMargin(24)
            }
        val view =
            PixelSpriteView(this).apply {
                spriteScale = scale
                setSprite(sprite.bitmap)
                contentDescription = entryLabel(sprite)
            }
        cell.addView(view)
        val scaleLabelRes = if (scale == 1) R.string.sprite_preview_1x else R.string.sprite_preview_4x
        cell.addView(labelView(getString(scaleLabelRes)))
        return cell
    }

    private fun entryLabel(sprite: LoadedSprite): String =
        getString(R.string.sprite_preview_entry, sprite.name, sprite.bitmap.width, sprite.bitmap.height)

    private fun labelView(text: String): TextView =
        TextView(this).apply {
            this.text = text
            typeface = Typeface.MONOSPACE
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 12f
        }

    private fun messageView(text: String): TextView =
        labelView(text).apply {
            layoutParams =
                LinearLayout
                    .LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).withTopMargin(24)
        }

    private fun LinearLayout.LayoutParams.withTopMargin(dp: Int): LinearLayout.LayoutParams =
        apply {
            topMargin = dpToPx(dp)
        }

    private fun LinearLayout.LayoutParams.withRightMargin(dp: Int): LinearLayout.LayoutParams =
        apply {
            rightMargin = dpToPx(dp)
        }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()
}
