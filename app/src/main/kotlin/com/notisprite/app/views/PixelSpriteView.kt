package com.notisprite.app.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import androidx.core.content.withStyledAttributes
import com.notisprite.app.R
import kotlin.math.roundToInt

/** Sprite animation behaviours (design §3.3, milestone M6). */
enum class SpriteAnimationMode {
    /** Smooth alpha fade between the intensity floor and 100%. */
    BREATHING,

    /** Scale expands and contracts around the nominal sprite size. */
    PIXEL_PULSE,

    /** Classical hardware-LED style blink on/off. */
    STATIC_BLINK,
}

/**
 * Draws a pixel-art sprite with hard, nearest-neighbour edges on a true-black
 * canvas (design §5.1, milestone M1).
 *
 * The display size is [spriteScale] * the source bitmap size, so a 16x16 sprite
 * at scale 4 occupies 64x64 px and a 24x24 sprite at scale 4 occupies 96x96 px.
 * No pre-scaling happens anywhere: the bitmap is decoded at its native size and
 * the only scaling is the [Canvas.drawBitmap] destination rect below, filtered
 * with [Paint.isFilterBitmap] disabled so no bilinear blur can creep in.
 */
class PixelSpriteView
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0,
    ) : View(context, attrs, defStyleAttr) {
        private val paint =
            Paint().apply {
                isAntiAlias = false // Retains sharp pixel boundaries.
                isFilterBitmap = false // Nearest-neighbour only; never smooth-scale.
                isDither = false
            }

        private val destRect = Rect()

        /** Current sprite, or null while nothing should be drawn beyond the black fill. */
        var spriteBitmap: Bitmap? = null
            private set

        /**
         * Integer upscale factor applied to the native sprite size. Must be >= 1.
         * Changing it re-measures the view so wrap_content sizes follow the sprite.
         */
        var spriteScale: Int = DEFAULT_SCALE
            set(value) {
                require(value >= 1) { "spriteScale must be >= 1, was $value" }
                if (field != value) {
                    field = value
                    requestLayout()
                    invalidate()
                }
            }

        /**
         * When true (the default) every draw first fills the whole view with opaque
         * #000000, so transparent sprite pixels and any window background behind the
         * view render as powered-off AMOLED black rather than compositing over
         * whatever happens to be underneath.
         */
        var fillBackground: Boolean = true
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        /**
         * Burn-in protection offset in px (M4), applied on top of the centred
         * position at draw time and clamped by [clampedOffset] so the sprite can
         * never leave the view bounds.
         */
        var spriteOffsetX: Int = 0
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        var spriteOffsetY: Int = 0
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        /** Current animation mode (M6). Switching resets the animation to full brightness/nominal size. */
        var animationMode: SpriteAnimationMode = SpriteAnimationMode.BREATHING
            set(value) {
                if (field != value) {
                    field = value
                    resetAnimationState()
                }
            }

        /** Animation speed multiplier: 1.0 = nominal cadence, must be > 0. */
        var animationSpeed: Float = 1f
            set(value) {
                require(value > 0f && value.isFinite()) { "animationSpeed must be > 0, was $value" }
                field = value
            }

        /**
         * Effect depth in 0..1: breathing/blink fade floor and pulse amplitude
         * scale with it (0.8 reproduces the spec's 20% breathing floor).
         */
        var animationIntensity: Float = DEFAULT_INTENSITY
            set(value) {
                require(value in 0f..1f) { "animationIntensity must be in 0..1, was $value" }
                field = value
                invalidate()
            }

        private var currentAlpha = 255
        private var isFadingOut = true
        private var pulsePhase = 0f
        private var pulseFactor = 1f
        private var blinkOn = true
        private var lastAnimationFrameNanos = 0L

        /** True while the [Choreographer]-driven animation is running. */
        var isAnimationRunning: Boolean = false
            private set

        private val animationFrameCallback =
            object : Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    if (!isAnimationRunning) return
                    if (frameTimeNanos - lastAnimationFrameNanos >= stepIntervalNs(animationMode, animationSpeed)) {
                        lastAnimationFrameNanos = frameTimeNanos
                        stepAnimation()
                    }
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }

        init {
            context.withStyledAttributes(attrs, R.styleable.PixelSpriteView, defStyleAttr, 0) {
                spriteScale = getInt(R.styleable.PixelSpriteView_spriteScale, DEFAULT_SCALE)
                fillBackground = getBoolean(R.styleable.PixelSpriteView_fillBackground, true)
            }
            // Opaque black from the start; callers must not rely on a transparent window.
            setBackgroundColor(Color.BLACK)
        }

        fun setSprite(bitmap: Bitmap?) {
            spriteBitmap = bitmap
            requestLayout()
            invalidate()
        }

        override fun onMeasure(
            widthMeasureSpec: Int,
            heightMeasureSpec: Int,
        ) {
            val bitmap = spriteBitmap
            val desiredWidth = bitmap?.let { displaySizePx(it.width, spriteScale) } ?: suggestedMinimumWidth
            val desiredHeight = bitmap?.let { displaySizePx(it.height, spriteScale) } ?: suggestedMinimumHeight
            val width = resolveSize(desiredWidth + paddingLeft + paddingRight, widthMeasureSpec)
            val height = resolveSize(desiredHeight + paddingTop + paddingBottom, heightMeasureSpec)
            setMeasuredDimension(width, height)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (fillBackground) {
                // Opaque true black; drawColor is unaffected by paint alpha/filtering.
                canvas.drawColor(Color.BLACK)
            }
            val bitmap = spriteBitmap ?: return

            paint.alpha = currentAlpha

            // Pulse mode scales around the nominal size; other modes draw at it.
            // Measure stays nominal so pulsing never thrashes layout.
            val pulse = if (animationMode == SpriteAnimationMode.PIXEL_PULSE) pulseFactor else 1f
            val displayWidth = scaledDisplaySizePx(bitmap.width, spriteScale, pulse)
            val displayHeight = scaledDisplaySizePx(bitmap.height, spriteScale, pulse)
            // Integer-centred so source pixels always land on whole device pixels,
            // plus the clamped burn-in offset (M4).
            val offsetX = clampedOffset(spriteOffsetX, contentWidth, displayWidth)
            val offsetY = clampedOffset(spriteOffsetY, contentHeight, displayHeight)
            val left = paddingLeft + (contentWidth - displayWidth) / 2 + offsetX
            val top = paddingTop + (contentHeight - displayHeight) / 2 + offsetY
            destRect.set(left, top, left + displayWidth, top + displayHeight)
            canvas.drawBitmap(bitmap, null, destRect, paint)
        }

        /**
         * Starts the animation on the display frame clock (M4, generalised in
         * M6): a [Choreographer] callback steps the current [animationMode] at
         * a throttled rate instead of callers polling [stepAnimation] manually.
         */
        fun startAnimation() {
            if (isAnimationRunning) return
            isAnimationRunning = true
            lastAnimationFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(animationFrameCallback)
        }

        /** Stops the animation; safe to call when already stopped. */
        fun stopAnimation() {
            if (!isAnimationRunning) return
            isAnimationRunning = false
            Choreographer.getInstance().removeFrameCallback(animationFrameCallback)
        }

        override fun onDetachedFromWindow() {
            stopAnimation()
            super.onDetachedFromWindow()
        }

        /** One animation step for the current mode, called by the driver above. */
        fun stepAnimation() {
            when (animationMode) {
                SpriteAnimationMode.BREATHING -> stepBreathing()
                SpriteAnimationMode.PIXEL_PULSE -> {
                    pulsePhase = (pulsePhase + PULSE_PHASE_STEP) % 1f
                    pulseFactor = pulseFactor(pulsePhase, animationIntensity)
                    currentAlpha = MAX_ALPHA
                }

                SpriteAnimationMode.STATIC_BLINK -> {
                    blinkOn = !blinkOn
                    currentAlpha = if (blinkOn) MAX_ALPHA else breathingMinAlpha(animationIntensity)
                }
            }
            invalidate()
        }

        private fun stepBreathing() {
            val minAlpha = breathingMinAlpha(animationIntensity)
            if (isFadingOut) {
                currentAlpha -= ALPHA_STEP
                if (currentAlpha <= minAlpha) {
                    currentAlpha = minAlpha
                    isFadingOut = false
                }
            } else {
                currentAlpha += ALPHA_STEP
                if (currentAlpha >= MAX_ALPHA) {
                    currentAlpha = MAX_ALPHA
                    isFadingOut = true
                }
            }
        }

        private fun resetAnimationState() {
            currentAlpha = MAX_ALPHA
            isFadingOut = true
            pulsePhase = 0f
            pulseFactor = 1f
            blinkOn = true
            invalidate()
        }

        private val contentWidth: Int get() = width - paddingLeft - paddingRight
        private val contentHeight: Int get() = height - paddingTop - paddingBottom

        companion object {
            const val DEFAULT_SCALE = 4
            const val DEFAULT_INTENSITY = 0.8f // Breathing floor = 20% alpha, per spec.
            private const val MAX_ALPHA = 255
            private const val ALPHA_STEP = 10
            private const val PULSE_PHASE_STEP = 0.08f

            /** Base alpha/scale-step cadence at speed 1.0: 100ms between steps. */
            private const val STEP_INTERVAL_NS = 100_000_000L

            /** Blink cadence at speed 1.0: 500ms per on/off half-cycle. */
            private const val BLINK_INTERVAL_NS = 500_000_000L

            /** Breathing/blink fade floor for [intensity]: 0 -> opaque, 1 -> fully transparent. Pure, for tests. */
            fun breathingMinAlpha(intensity: Float): Int {
                require(intensity in 0f..1f) { "intensity must be in 0..1, was $intensity" }
                return (MAX_ALPHA * (1f - intensity)).roundToInt().coerceIn(0, MAX_ALPHA)
            }

            /** Pulse half-amplitude for [intensity]: 0.05 at 0, 0.35 at 1. Pure, for tests. */
            fun pulseAmplitude(intensity: Float): Float {
                require(intensity in 0f..1f) { "intensity must be in 0..1, was $intensity" }
                return 0.05f + 0.30f * intensity
            }

            /**
             * Scale factor at [phase] (0..1, triangle wave) for [intensity]:
             * `1 - amplitude` at phase 0/1, rising to `1 + amplitude` at phase
             * 0.5. Pure, for tests.
             */
            fun pulseFactor(
                phase: Float,
                intensity: Float,
            ): Float {
                require(phase in 0f..1f) { "phase must be in 0..1, was $phase" }
                val amplitude = pulseAmplitude(intensity)
                val triangle = if (phase < 0.5f) phase * 2f else 2f - phase * 2f // 0 -> 1 -> 0
                return 1f - amplitude + 2f * amplitude * triangle
            }

            /** Frame-step interval for [mode] at [speed] multiplier. Pure, for tests. */
            fun stepIntervalNs(
                mode: SpriteAnimationMode,
                speed: Float,
            ): Long {
                require(speed > 0f && speed.isFinite()) { "speed must be > 0, was $speed" }
                val base = if (mode == SpriteAnimationMode.STATIC_BLINK) BLINK_INTERVAL_NS else STEP_INTERVAL_NS
                return (base / speed).toLong().coerceAtLeast(1L)
            }

            /** Display size when a pulse [factor] applies. Pure, for tests. */
            fun scaledDisplaySizePx(
                sourceSizePx: Int,
                scale: Int,
                factor: Float,
            ): Int {
                require(factor > 0f && factor.isFinite()) { "factor must be > 0, was $factor" }
                return (displaySizePx(sourceSizePx, scale) * factor).roundToInt().coerceAtLeast(1)
            }

            /**
             * Clamps a burn-in [offset] so a sprite of [displaySize] px centred in
             * [contentSize] px never leaves the content bounds. Pure, for tests.
             */
            fun clampedOffset(
                offset: Int,
                contentSize: Int,
                displaySize: Int,
            ): Int {
                require(contentSize >= 0) { "contentSize must be >= 0, was $contentSize" }
                require(displaySize >= 0) { "displaySize must be >= 0, was $displaySize" }
                if (displaySize >= contentSize) return 0
                val maxOffset = (contentSize - displaySize) / 2
                return offset.coerceIn(-maxOffset, maxOffset)
            }

            /** On-screen size in px for one source dimension at [scale]. Pure, for tests. */
            fun displaySizePx(
                sourceSizePx: Int,
                scale: Int,
            ): Int {
                require(sourceSizePx >= 0) { "sourceSizePx must be >= 0, was $sourceSizePx" }
                require(scale >= 1) { "scale must be >= 1, was $scale" }
                return sourceSizePx * scale
            }
        }
    }
