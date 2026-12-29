package org.spotube.spotube.modules.plugin

import com.goncalossilva.murmurhash.MurmurHash3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BuiltInPluginsMigrationTest {

    private fun expectedHash(name: String, author: String): String =
        MurmurHash3().hash32x86("$name:$author".encodeToByteArray()).toUInt().toString(16)

    @Test
    fun canonicalBuiltInIdsStayPinnedToV631Hashes() {
        assertEquals(expectedHash("NewPipe YouTube", "KIWI Team"), NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.id)
        assertEquals(expectedHash("LRCLib Lyrics", "KIWI Team"), LRCLIB_BUILT_IN_PLUGIN.id)
        assertEquals("KIWI Team", NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.author)
        assertEquals("KIWI Team", LRCLIB_BUILT_IN_PLUGIN.author)
        assertEquals("TeamNewPipe / Built-in", NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.displayAuthor)
        assertEquals("LRCLib / Built-in", LRCLIB_BUILT_IN_PLUGIN.displayAuthor)
    }

    @Test
    fun v640LegacyBuiltInIdsAreRecognizedAndMigrated() {
        val v640NewPipe = NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.copy(author = "TeamNewPipe / Built-in")
        val v640LrcLib = LRCLIB_BUILT_IN_PLUGIN.copy(author = "LRCLib / Built-in")
        val spotify = PluginEntry(
            name = "Spotify",
            version = "1.1.0",
            apiVersion = PLUGIN_API_VERSION,
            description = "Spotify metadata plugin",
            author = "Sonic Liberation",
            capabilities = listOf(PluginCapability.NETWORK_REQUESTS, PluginCapability.WEBVIEW),
            abilities = listOf(PluginAbility.METADATA),
            contact = "",
            repository = "",
            bugs = "",
            license = ""
        )

        assertTrue(v640NewPipe.isBuiltIn)
        assertTrue(v640LrcLib.isBuiltIn)
        assertFalse(spotify.isBuiltIn)
        assertEquals(NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.id, resolveBuiltInPluginById(v640NewPipe.id)?.id)
        assertEquals(LRCLIB_BUILT_IN_PLUGIN.id, resolveBuiltInPluginById(v640LrcLib.id)?.id)
        assertEquals("Sonic Liberation", spotify.displayAuthor)

        val migrated = normalizePersistedPluginsState(
            PluginManagerStates.Data(
                plugins = listOf(v640NewPipe, v640LrcLib, spotify),
                selectedPlugins = mapOf(
                    PluginAbility.METADATA to spotify,
                    PluginAbility.AUDIO to v640NewPipe,
                    PluginAbility.LYRICS to v640LrcLib
                )
            )
        )

        assertEquals(3, migrated.plugins.size)
        assertEquals(NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN, migrated.selectedPlugins[PluginAbility.AUDIO])
        assertEquals(LRCLIB_BUILT_IN_PLUGIN, migrated.selectedPlugins[PluginAbility.LYRICS])
        assertEquals(spotify, migrated.selectedPlugins[PluginAbility.METADATA])
    }

    @Test
    fun v631PersistedStateNeverDuplicatesBuiltInsOrBreaksSelection() {
        val v631NewPipe = NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.copy(description = "older description")
        val spotify = PluginEntry(
            name = "Spotify",
            version = "1.1.0",
            apiVersion = PLUGIN_API_VERSION,
            description = "Spotify metadata plugin",
            author = "Sonic Liberation",
            capabilities = listOf(PluginCapability.NETWORK_REQUESTS, PluginCapability.WEBVIEW),
            abilities = listOf(PluginAbility.METADATA),
            contact = "",
            repository = "",
            bugs = "",
            license = ""
        )

        val migrated = normalizePersistedPluginsState(
            PluginManagerStates.Data(
                plugins = listOf(v631NewPipe, spotify),
                selectedPlugins = mapOf(
                    PluginAbility.METADATA to spotify,
                    PluginAbility.AUDIO to v631NewPipe
                )
            )
        )

        assertEquals(3, migrated.plugins.size)
        assertEquals(NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN, migrated.selectedPlugins[PluginAbility.AUDIO])
        assertEquals(spotify, migrated.selectedPlugins[PluginAbility.METADATA])
        assertTrue(migrated.plugins.none { it.author == "KIWI Team" && it != NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN && it != LRCLIB_BUILT_IN_PLUGIN })
    }
}
