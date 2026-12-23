package com.notisprite.app.data

import com.notisprite.app.managers.StackingStrategy
import com.notisprite.app.views.PixelSpriteView
import com.notisprite.app.views.SpriteAnimationMode

/**
 * Every user-facing setting (milestone M6), persisted by
 * [AppSettingsRepository] and applied by `OverlayManager` from the next alert
 * on (live, via the settings flow, while the listener service runs).
 */
data class AppSettings(
    val enabled: Boolean = true,
    val spriteScale: Int = DEFAULT_SPRITE_SCALE,
    val animationMode: SpriteAnimationMode = SpriteAnimationMode.BREATHING,
    val animationSpeed: Float = DEFAULT_ANIMATION_SPEED,
    val animationIntensity: Float = PixelSpriteView.DEFAULT_INTENSITY,
    val alertDurationMs: Long = DEFAULT_ALERT_DURATION_MS,
    val cycleIntervalMs: Long = DEFAULT_CYCLE_INTERVAL_MS,
    val stackingStrategy: StackingStrategy = StackingStrategy.CYCLE,
) {
    init {
        require(spriteScale in MIN_SPRITE_SCALE..MAX_SPRITE_SCALE) {
            "spriteScale must be in $MIN_SPRITE_SCALE..$MAX_SPRITE_SCALE, was $spriteScale"
        }
        require(animationSpeed.isFinite() && animationSpeed > 0f) {
            "animationSpeed must be > 0, was $animationSpeed"
        }
        require(animationIntensity in 0f..1f) { "animationIntensity must be in 0..1, was $animationIntensity" }
        require(alertDurationMs > 0) { "alertDurationMs must be > 0, was $alertDurationMs" }
        require(cycleIntervalMs > 0) { "cycleIntervalMs must be > 0, was $cycleIntervalMs" }
    }

    /** Micro-sprite scale for side-by-side stacking: half the full size, at least 1. */
    val sideBySideScale: Int get() = maxOf(1, spriteScale / 2)

    companion object {
        const val DEFAULT_SPRITE_SCALE = 6
        const val MIN_SPRITE_SCALE = 1
        const val MAX_SPRITE_SCALE = 12
        const val DEFAULT_ANIMATION_SPEED = 1f
        const val DEFAULT_ALERT_DURATION_MS = 10_000L
        const val DEFAULT_CYCLE_INTERVAL_MS = 3_000L
    }
}
