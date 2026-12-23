package com.notisprite.app

import android.app.Application
import com.notisprite.app.data.AppSettingsRepository
import com.notisprite.app.managers.SpriteMapper
import timber.log.Timber

/**
 * Process-wide singletons shared by the UI and the notification listener
 * service (same process): one [SpriteMapper] and one [AppSettingsRepository]
 * so mapping overrides/settings written in the UI apply to the next alert
 * without a service restart.
 */
class NotiSpriteApp : Application() {
    val spriteMapper: SpriteMapper by lazy { SpriteMapper(applicationContext) }

    val appSettingsRepository: AppSettingsRepository by lazy { AppSettingsRepository(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }
}
