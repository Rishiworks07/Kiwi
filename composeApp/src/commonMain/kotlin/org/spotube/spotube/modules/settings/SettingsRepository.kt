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

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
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
        internal val SETTINGS_KEY = stringPreferencesKey("user_settings")
        internal val KIWI_UI_MIGRATED_KEY = booleanPreferencesKey("kiwi_ui_v1_applied")
        internal val KIWI_JAM_SERVER_MIGRATED_KEY = booleanPreferencesKey("kiwi_jam_server_v1_migrated")
        internal const val LEGACY_UPSTREAM_JAM_SERVER_URL = "https://jam.spotube.cc"

        /**
         * Lenient so settings written by older builds (which stored `accentColor` /
         * `surfaceTheme` instead of the Millennium `palette`) still decode, and so a
         * missing field falls back to its default.
         */
        internal val settingsJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        internal val defaultAppSettings = UserSettings(
            theme = Theme.LIGHT,
            selectedThemeId = BuiltInThemes.KIWI_ID
        )

        internal fun applyPendingMigrations(
            settings: UserSettings,
            uiMigrated: Boolean,
            jamServerMigrated: Boolean
        ): UserSettings {
            var result = settings
            if (!uiMigrated && result.selectedThemeId == null) {
                result = result.copy(theme = Theme.LIGHT, selectedThemeId = BuiltInThemes.KIWI_ID)
            }
            if (!jamServerMigrated) {
                val trimmed = result.jamServerUrl.trim().trimEnd('/')
                if (trimmed.isEmpty() || trimmed.equals(LEGACY_UPSTREAM_JAM_SERVER_URL, ignoreCase = true)) {
                    result = result.copy(jamServerUrl = DEFAULT_JAM_SERVER_URL)
                }
            }
            return result
        }

        internal fun migratePreferences(prefs: MutablePreferences) {
            val uiMigrated = prefs[KIWI_UI_MIGRATED_KEY] == true
            val jamServerMigrated = prefs[KIWI_JAM_SERVER_MIGRATED_KEY] == true
            if (uiMigrated && jamServerMigrated) return

            val existing = prefs[SETTINGS_KEY]?.let {
                runCatching { settingsJson.decodeFromString<UserSettings>(it) }.getOrNull()
            }
            val migrated = if (existing == null) {
                defaultAppSettings
            } else {
                applyPendingMigrations(existing, uiMigrated, jamServerMigrated)
            }
            prefs[SETTINGS_KEY] = settingsJson.encodeToString(migrated)
            prefs[KIWI_UI_MIGRATED_KEY] = true
            prefs[KIWI_JAM_SERVER_MIGRATED_KEY] = true
        }

        internal fun decodePreferences(prefs: Preferences): UserSettings {
            val json = prefs[SETTINGS_KEY] ?: return defaultAppSettings
            val decoded = settingsJson.decodeFromString<UserSettings>(json)
            return applyPendingMigrations(
                decoded,
                uiMigrated = prefs[KIWI_UI_MIGRATED_KEY] == true,
                jamServerMigrated = prefs[KIWI_JAM_SERVER_MIGRATED_KEY] == true
            )
        }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // Apply one-time KIWI defaults (bright theme and KIWI's Jam server) for fresh installs
        // and upgrades carried over from earlier builds; explicit user changes afterward stick.
        scope.launch {
            database.settingsDataStore.edit(::migratePreferences)
        }
    }

    override val userSettings: StateFlow<UserSettings> = database.settingsDataStore.data
        .map(::decodePreferences)
        .stateIn(
            scope,
            started = SharingStarted.Eagerly,
            initialValue = defaultAppSettings
        )

    override suspend fun updateSettings(newSettings: UserSettings) {
        database.settingsDataStore.edit { prefs ->
            prefs[SETTINGS_KEY] = settingsJson.encodeToString(newSettings)
        }
    }

    suspend fun getCurrentSettings(): UserSettings =
        decodePreferences(database.settingsDataStore.data.first())
}
