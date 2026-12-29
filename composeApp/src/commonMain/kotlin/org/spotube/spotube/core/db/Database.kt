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

package org.spotube.spotube.core.db

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.spotube.spotube.core.paths.Paths
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM

@Suppress("EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING")
class Database(val paths: Paths) {
    /**
     * True when Spotube had already written its own data before this process started. Captured
     * synchronously at construction time — the earliest point, before any eager service can
     * create a fresh store — so it reliably tells a brand-new install apart from an upgrade of
     * an existing one (used to skip the first-run onboarding on upgrades).
     */
    val isExistingInstall: Boolean = runCatching {
        val dataDirPath = paths.getApplicationDataDirPath()
        EXISTING_INSTALL_PROBE_FILES.any { fileName ->
            FileSystem.SYSTEM.exists("$dataDirPath/$fileName".toPath())
        }
    }.getOrDefault(false)

    val settingsDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { "${paths.getApplicationDataDirPath()}/kiwi.preferences_pb".toPath() }
        )
    }
    val pluginsDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { "${paths.getApplicationDataDirPath()}/kiwi_plugins.preferences_pb".toPath() }
        )
    }

    val matchedTracksDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { "${paths.getApplicationDataDirPath()}/kiwi_matched_tracks.preferences_pb".toPath() }
        )
    }

    val audioPlayerQueueDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_audio_player_queue.preferences_pb".toPath()) }
        )
    }

    val localMediaDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_local_media.preferences_pb".toPath()) }
        )
    }

    val blacklistDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { "${paths.getApplicationDataDirPath()}/kiwi_blacklist.preferences_pb".toPath() }
        )
    }

    /**
     * Online albums, playlists, and artists bookmarked on this device (when not signed in to an
     * online account or when the active metadata plugin doesn't support saving collections).
     */
    val localSavedCollectionsDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_saved_collections.preferences_pb".toPath()) }
        )
    }

    /**
     * User-created playlists of on-device tracks. Covers are stored as small base64 JPEGs
     * (see [org.spotube.spotube.modules.library.local.LocalCovers]), but the store is still
     * rebuildable only with user input, so cap it like the other caches instead of dropping it.
     */
    val localPlaylistsDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_local_playlists.preferences_pb".toPath()) }
        )
    }

    /**
     * Cached GitHub API answers and rate-limit state ([org.spotube.spotube.core.network.github.GitHubClient]), so
     * discovery and update checks don't spend the 60-requests-an-hour unauthenticated limit again after a restart.
     * Rebuildable, so it is capped like the other caches.
     */
    val githubCacheDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_github_cache.preferences_pb".toPath()) }
        )
    }

    /**
     * Loudness/silence/fade analyses of played tracks (`TrackAnalysisRepository`), one entry per
     * track. Rebuildable (each is measured again on demand), so it is capped like the other caches.
     */
    val trackAnalysisDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_track_analysis.preferences_pb".toPath()) }
        )
    }

    /**
     * User-subscribed podcasts (RSS feed metadata and artwork URLs). Small JSON document
     * rebuildable only with user input, capped like the other caches.
     */
    val podcastsDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_podcasts.preferences_pb".toPath()) }
        )
    }

    /**
     * Metadata for tracks downloaded by KIWI (title, artists, album, duration, artwork URL, and
     * saved file path / content URI) so Downloads remains browsable and playable offline across restarts.
     */
    val downloadsDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { dropIfOversized("${paths.getApplicationDataDirPath()}/kiwi_downloads.preferences_pb".toPath()) }
        )
    }

    val windowStateDataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.createWithPath(
            produceFile = { "${paths.getApplicationDataDirPath()}/kiwi_window.preferences_pb".toPath() }
        )
    }

    /**
     * DataStore reads a whole preferences file into the heap. Earlier builds stored full-size
     * embedded covers as JSON number arrays in the queue and local media stores, growing them to
     * hundreds of MB and crashing with OutOfMemoryError on load (#3193). Both are rebuildable, so
     * drop one that is far past any sane size instead of loading it.
     */
    private fun dropIfOversized(path: okio.Path): okio.Path {
        runCatching {
            val size = FileSystem.SYSTEM.metadataOrNull(path)?.size ?: return path
            if (size > MAX_CACHE_STORE_BYTES) FileSystem.SYSTEM.delete(path)
        }
        return path
    }

    private companion object {
        const val MAX_CACHE_STORE_BYTES = 8L * 1024 * 1024

        /** Preference files written by previous launches; their presence means an upgrade. */
        val EXISTING_INSTALL_PROBE_FILES = listOf(
            "kiwi.preferences_pb",
            "kiwi_plugins.preferences_pb",
            "kiwi_matched_tracks.preferences_pb",
            "kiwi_audio_player_queue.preferences_pb",
            "kiwi_local_media.preferences_pb",
            "kiwi_blacklist.preferences_pb",
            "kiwi_cookies.preferences_pb")
    }
}

object DatabaseKeys {
    val PLUGINS_STATE_KEY = stringPreferencesKey("plugins_state")
    val AUDIO_PLAYER_QUEUE_STATE_KEY = stringPreferencesKey("audio_player_queue_state")
    val LOCAL_MEDIA_CACHE_STATE_KEY = stringPreferencesKey("local_media_cache_state")
    val LOCAL_MEDIA_LAST_SCAN_AT_KEY = longPreferencesKey("local_media_last_scan_at")
    val LOCAL_PLAYLISTS_STATE_KEY = stringPreferencesKey("local_playlists_state")
    val LOCAL_SAVED_COLLECTIONS_STATE_KEY = stringPreferencesKey("local_saved_collections_state")
    val PODCASTS_STATE_KEY = stringPreferencesKey("podcasts_state")
    val DOWNLOADS_STATE_KEY = stringPreferencesKey("downloads_state")
    val WINDOW_STATE_KEY = stringPreferencesKey("window_state")
}
