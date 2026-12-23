package com.notisprite.app.managers

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import timber.log.Timber

private val Context.spriteMappingsDataStore by preferencesDataStore(name = "sprite_mappings")

/** Encodes overrides as `package=asset;package=asset`. Pure, for tests. */
internal fun encodeOverrides(overrides: Map<String, String>): String =
    overrides.entries.joinToString(";") { (pkg, asset) -> "$pkg=$asset" }

/** Decodes [encodeOverrides] output; malformed entries are skipped. Pure, for tests. */
internal fun decodeOverrides(value: String?): Map<String, String> {
    if (value.isNullOrBlank()) return emptyMap()
    return value
        .split(";")
        .mapNotNull { entry ->
            val parts = entry.split("=", limit = 2)
            if (parts.size != 2) {
                null
            } else {
                val pkg = parts[0].trim()
                val asset = parts[1].trim()
                if (pkg.isNotEmpty() && asset.isNotEmpty()) pkg to asset else null
            }
        }.toMap()
}

/**
 * Package name -> sprite asset mapping (milestone M5).
 *
 * Resolution order: user overrides (persisted in DataStore) > built-in
 * defaults for well-known packages > [FALLBACK_ASSET]. Lookups are synchronous
 * against an in-memory map; [loadOverrides] hydrates it from DataStore at
 * startup, and [setOverride] updates memory and storage together.
 *
 * A null context disables persistence (unit tests); production passes the app
 * context from `OverlayManager`.
 */
class SpriteMapper(
    private val appContext: Context? = null,
    initialOverrides: Map<String, String> = emptyMap(),
    private val fallbackAsset: String = FALLBACK_ASSET,
) {
    private val overrides: MutableMap<String, String> = initialOverrides.toMutableMap()

    /** Sprite asset for [packageName], always non-null (falls back to [FALLBACK_ASSET]). */
    @Synchronized
    fun resolve(packageName: String): String = overrides[packageName] ?: BUILTIN_DEFAULTS[packageName] ?: fallbackAsset

    /** True when [packageName] resolves to the fallback asset (Palette tinting applies, M5). */
    fun isFallback(packageName: String): Boolean = resolve(packageName) == fallbackAsset

    /** Snapshot of current user overrides (for the M6 mapping editor). */
    @Synchronized
    fun userOverrides(): Map<String, String> = overrides.toMap()

    /** Hydrates in-memory overrides from DataStore. No-op without a context. */
    suspend fun loadOverrides() {
        val context = appContext ?: return
        val stored = decodeOverrides(context.spriteMappingsDataStore.data.first()[KEY_OVERRIDES])
        synchronized(this) {
            overrides.clear()
            overrides.putAll(stored)
        }
        Timber.d("SpriteMapper loaded %d user overrides", stored.size)
    }

    /** Records [asset] for [packageName] in memory and (when available) DataStore. */
    suspend fun setOverride(
        packageName: String,
        asset: String,
    ) {
        require(packageName.isNotBlank()) { "packageName must not be blank" }
        require(asset.isNotBlank()) { "asset must not be blank" }
        val snapshot =
            synchronized(this) {
                overrides[packageName] = asset
                overrides.toMap()
            }
        val context = appContext ?: return
        context.spriteMappingsDataStore.edit { prefs ->
            prefs[KEY_OVERRIDES] = encodeOverrides(snapshot)
        }
    }

    companion object {
        const val FALLBACK_ASSET = "ghost.png"

        /** Curated defaults for common packages; everything else uses [FALLBACK_ASSET]. */
        val BUILTIN_DEFAULTS: Map<String, String> =
            mapOf(
                "com.google.android.gm" to "envelope.png",
                "com.microsoft.office.outlook" to "envelope.png",
                "com.google.android.apps.messaging" to "chat.png",
                "com.whatsapp" to "chat.png",
                "org.telegram.messenger" to "chat.png",
                "com.google.android.dialer" to "bell.png",
                "com.google.android.youtube" to "star.png",
            )

        private val KEY_OVERRIDES = stringPreferencesKey("overrides_v1")
    }
}
