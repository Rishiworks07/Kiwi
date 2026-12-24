/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.modules.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.launch
import org.spotube.spotube.core.db.Database
import org.spotube.spotube.core.ui.theming.engine.BuiltInThemes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json

/** Narrow read-only view over the current [UserSettings], for consumers (like
 * [org.spotube.spotube.core.server.StreamingUrlRepository]) that only need to read the
 * user's streaming preferences without depending on the full [SettingsRepository]. */
interface UserSettingsSource {
    val userSettings: StateFlow<UserSettings>
}

/** [UserSettingsSource] that can also save, for consumers that update a setting or two. */
interface UserSettingsStore : UserSettingsSource {
    suspend fun updateSettings(newSettings: UserSettings)
}

class SettingsRepository(private val database: Database) : UserSettingsStore {
    companion object {
        private val SETTINGS_KEY = stringPreferencesKey("user_settings")
        private val KIWI_UI_MIGRATED_KEY = booleanPreferencesKey("kiwi_ui_v1_applied")

        /**
         * Lenient so settings written by older builds (which stored `accentColor` /
         * `surfaceTheme` instead of the Millennium `palette`) still decode, and so a
         * missing field falls back to its default.
         */
        private val settingsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val defaultAppSettings = UserSettings(
        theme = Theme.LIGHT,
        selectedThemeId = BuiltInThemes.KIWI_ID
    )

    init {
        // Apply the KIWI bright theme once for both fresh installs and profiles carried over
        // from earlier builds with no explicit theme selected; user changes afterward stick.
        scope.launch {
            database.settingsDataStore.edit { prefs ->
                if (prefs[KIWI_UI_MIGRATED_KEY] != true) {
                    val existing = prefs[SETTINGS_KEY]?.let {
                        runCatching { settingsJson.decodeFromString<UserSettings>(it) }.getOrNull()
                    }
                    val migrated = when {
                        existing == null -> defaultAppSettings
                        existing.selectedThemeId == null -> existing.copy(
                            theme = Theme.LIGHT,
                            selectedThemeId = BuiltInThemes.KIWI_ID
                        )
                        else -> existing
                    }
                    prefs[SETTINGS_KEY] = settingsJson.encodeToString(migrated)
                    prefs[KIWI_UI_MIGRATED_KEY] = true
                }
            }
        }
    }

    override val userSettings: StateFlow<UserSettings> = database.settingsDataStore.data.map { prefs ->
        val json = prefs[SETTINGS_KEY]
        if (json != null) {
            val decoded = settingsJson.decodeFromString<UserSettings>(json as String)
            if (prefs[KIWI_UI_MIGRATED_KEY] != true && decoded.selectedThemeId == null) {
                decoded.copy(theme = Theme.LIGHT, selectedThemeId = BuiltInThemes.KIWI_ID)
            } else {
                decoded
            }
        } else {
            defaultAppSettings
        }
    }.stateIn(
        scope,
        started = SharingStarted.Eagerly,
        initialValue = defaultAppSettings
    )

    override suspend fun updateSettings(newSettings: UserSettings) {
        database.settingsDataStore.edit { prefs ->
            prefs[SETTINGS_KEY] = settingsJson.encodeToString(newSettings)
        }
    }

    suspend fun getCurrentSettings(): UserSettings {
        val preferences = database.settingsDataStore.data.first()
        val storedJson = preferences[SETTINGS_KEY] ?: return defaultAppSettings
        return settingsJson.decodeFromString<UserSettings>(storedJson)
    }
}
