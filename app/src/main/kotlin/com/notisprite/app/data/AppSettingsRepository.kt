package com.notisprite.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.notisprite.app.managers.StackingStrategy
import com.notisprite.app.views.SpriteAnimationMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.appSettingsDataStore by preferencesDataStore(name = "settings")

private val KEY_ENABLED = booleanPreferencesKey("enabled")
private val KEY_SPRITE_SCALE = intPreferencesKey("sprite_scale")
private val KEY_ANIMATION_MODE = stringPreferencesKey("animation_mode")
private val KEY_ANIMATION_SPEED = floatPreferencesKey("animation_speed")
private val KEY_ANIMATION_INTENSITY = floatPreferencesKey("animation_intensity")
private val KEY_ALERT_DURATION_MS = longPreferencesKey("alert_duration_ms")
private val KEY_CYCLE_INTERVAL_MS = longPreferencesKey("cycle_interval_ms")
private val KEY_STACKING_STRATEGY = stringPreferencesKey("stacking_strategy")

/** Encodes settings for storage. Pure, for tests. */
internal fun AppSettings.toPreferences(): Preferences =
    preferencesOf(
        KEY_ENABLED to enabled,
        KEY_SPRITE_SCALE to spriteScale,
        KEY_ANIMATION_MODE to animationMode.name,
        KEY_ANIMATION_SPEED to animationSpeed,
        KEY_ANIMATION_INTENSITY to animationIntensity,
        KEY_ALERT_DURATION_MS to alertDurationMs,
        KEY_CYCLE_INTERVAL_MS to cycleIntervalMs,
        KEY_STACKING_STRATEGY to stackingStrategy.name,
    )

/**
 * Decodes settings, falling back to defaults per-field and clamping ranges so
 * a corrupt/hand-edited value can never crash `AppSettings` validation.
 * Pure, for tests.
 */
internal fun appSettingsFromPreferences(prefs: Preferences): AppSettings {
    val defaults = AppSettings()
    return AppSettings(
        enabled = prefs[KEY_ENABLED] ?: defaults.enabled,
        spriteScale = (prefs[KEY_SPRITE_SCALE] ?: defaults.spriteScale)
            .coerceIn(AppSettings.MIN_SPRITE_SCALE, AppSettings.MAX_SPRITE_SCALE),
        animationMode = prefs[KEY_ANIMATION_MODE]?.let { name ->
            SpriteAnimationMode.entries.firstOrNull { it.name == name }
        } ?: defaults.animationMode,
        animationSpeed = prefs[KEY_ANIMATION_SPEED]?.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.25f, 4f)
            ?: defaults.animationSpeed,
        animationIntensity = prefs[KEY_ANIMATION_INTENSITY]?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
            ?: defaults.animationIntensity,
        alertDurationMs = prefs[KEY_ALERT_DURATION_MS]?.takeIf { it > 0 } ?: defaults.alertDurationMs,
        cycleIntervalMs = prefs[KEY_CYCLE_INTERVAL_MS]?.takeIf { it > 0 } ?: defaults.cycleIntervalMs,
        stackingStrategy = prefs[KEY_STACKING_STRATEGY]?.let { name ->
            StackingStrategy.entries.firstOrNull { it.name == name }
        } ?: defaults.stackingStrategy,
    )
}

/**
 * DataStore-backed persistence for [AppSettings] (milestone M6) — the same
 * store the listener's `OverlayManager` observes, so a change in the settings
 * screen applies to the next alert (and live, if an overlay is up).
 */
class AppSettingsRepository(private val appContext: Context) {

    /** Emits the current settings now and after every save; defaults on read IO failure. */
    fun observe(): Flow<AppSettings> =
        appContext.appSettingsDataStore.data
            .catch { error ->
                if (error is IOException) emit(Preferences.EMPTY) else throw error
            }.map { prefs -> appSettingsFromPreferences(prefs) }

    suspend fun load(): AppSettings = observe().first()

    suspend fun save(settings: AppSettings) {
        appContext.appSettingsDataStore.edit { prefs ->
            prefs.clear()
            prefs.putAll(settings.toPreferences().asMap())
        }
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        save(transform(load()))
    }
}
