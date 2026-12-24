package org.spotube.spotube.modules.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsRepositoryTest {
    private fun tempStore() = Files.createTempDirectory("settings-repo-test").toFile().let { dir ->
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { File(dir, "kiwi.preferences_pb").absolutePath.toPath() }
        )
    }

    @Test
    fun migratesLegacyUpstreamJamServerUrlOnce() = runBlocking {
        val store = tempStore()
        store.edit { prefs ->
            prefs[SettingsRepository.KIWI_UI_MIGRATED_KEY] = true
            prefs[SettingsRepository.SETTINGS_KEY] = SettingsRepository.settingsJson.encodeToString(
                UserSettings(jamServerUrl = "https://jam.spotube.cc/")
            )
        }

        // Before edit finishes, read path still returns the migrated URL.
        assertEquals(
            DEFAULT_JAM_SERVER_URL,
            SettingsRepository.decodePreferences(store.data.first()).jamServerUrl
        )

        store.edit(SettingsRepository::migratePreferences)
        val after = store.data.first()
        assertTrue(after[SettingsRepository.KIWI_JAM_SERVER_MIGRATED_KEY] == true)
        assertEquals(DEFAULT_JAM_SERVER_URL, SettingsRepository.decodePreferences(after).jamServerUrl)

        // An explicit choice afterward is never overwritten on future startups.
        store.edit { prefs ->
            prefs[SettingsRepository.SETTINGS_KEY] = SettingsRepository.settingsJson.encodeToString(
                UserSettings(jamServerUrl = "https://jam.spotube.cc")
            )
        }
        store.edit(SettingsRepository::migratePreferences)
        assertEquals(
            "https://jam.spotube.cc",
            SettingsRepository.decodePreferences(store.data.first()).jamServerUrl
        )
    }

    @Test
    fun preservesCustomJamServerUrlDuringMigration() = runBlocking {
        val store = tempStore()
        val customUrl = "https://custom-jam.example.com"
        store.edit { prefs ->
            prefs[SettingsRepository.KIWI_UI_MIGRATED_KEY] = true
            prefs[SettingsRepository.SETTINGS_KEY] = SettingsRepository.settingsJson.encodeToString(
                UserSettings(jamServerUrl = customUrl)
            )
        }

        store.edit(SettingsRepository::migratePreferences)
        assertEquals(
            customUrl,
            SettingsRepository.decodePreferences(store.data.first()).jamServerUrl
        )
    }
}
