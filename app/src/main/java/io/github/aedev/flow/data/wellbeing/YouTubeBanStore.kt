package io.github.aedev.flow.data.wellbeing

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.safePreferencesDataStore
import io.github.aedev.flow.data.profile.StoreScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.youTubeBanDataStore by safePreferencesDataStore(
    name = "playback_quiet_window",
    scope = StoreScope.DEVICE,
)

/**
 * Device-wide storage for the hidden quiet window schedule. Stored under [StoreScope.DEVICE] so
 * profile switches and settings backups cannot bypass or expose it.
 */
@Singleton
class YouTubeBanStore
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        val settings: Flow<YouTubeBanSettings> =
            context.youTubeBanDataStore.data.map { prefs ->
                YouTubeBanSettings(
                    enabled = prefs[ENABLED] ?: true,
                    startMinuteOfDay =
                        YouTubeBanPolicy.validMinuteOfDay(
                            prefs[START_MINUTES],
                            YouTubeBanPolicy.DEFAULT_START_MINUTES,
                        ),
                    endMinuteOfDay =
                        YouTubeBanPolicy.validMinuteOfDay(
                            prefs[END_MINUTES],
                            YouTubeBanPolicy.DEFAULT_END_MINUTES,
                        ),
                )
            }

        suspend fun setSettings(settings: YouTubeBanSettings) {
            val normalized =
                YouTubeBanSettings(
                    enabled = settings.enabled,
                    startMinuteOfDay =
                        YouTubeBanPolicy.validMinuteOfDay(
                            settings.startMinuteOfDay,
                            YouTubeBanPolicy.DEFAULT_START_MINUTES,
                        ),
                    endMinuteOfDay =
                        YouTubeBanPolicy.validMinuteOfDay(
                            settings.endMinuteOfDay,
                            YouTubeBanPolicy.DEFAULT_END_MINUTES,
                        ),
                )
            context.youTubeBanDataStore.edit { prefs ->
                prefs[ENABLED] = normalized.enabled
                prefs[START_MINUTES] = normalized.startMinuteOfDay
                prefs[END_MINUTES] = normalized.endMinuteOfDay
            }
            YouTubeBanRuntime.updateSettings(normalized)
        }

        private companion object {
            val ENABLED = booleanPreferencesKey("quiet_window_enabled")
            val START_MINUTES = intPreferencesKey("quiet_window_start_minutes")
            val END_MINUTES = intPreferencesKey("quiet_window_end_minutes")
        }
    }
