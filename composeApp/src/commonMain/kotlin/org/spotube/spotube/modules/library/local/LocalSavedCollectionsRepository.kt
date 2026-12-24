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

package org.spotube.spotube.modules.library.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.spotube.core.db.DatabaseKeys

@Serializable
data class LocalSavedCollectionsState(
    val albums: List<MetadataAlbum.Detailed> = emptyList(),
    val playlists: List<MetadataPlaylist> = emptyList(),
    val artists: List<MetadataArtist.Basic> = emptyList()
)

/**
 * Stores online albums, playlists, and artists saved/followed on this device so the library Heart
 * works even without signing into an online metadata plugin account (e.g., YouTube Music).
 */
class LocalSavedCollectionsRepository(private val store: DataStore<Preferences>) {
    private val json = Json {
        ignoreUnknownKeys = true
    }

    val stateFlow: Flow<LocalSavedCollectionsState> = store.data
        .map { prefs -> decodeState(prefs[DatabaseKeys.LOCAL_SAVED_COLLECTIONS_STATE_KEY]) }
        .catch { emit(LocalSavedCollectionsState()) }

    val albumsFlow: Flow<List<MetadataAlbum.Detailed>> = stateFlow.map { it.albums }
    val playlistsFlow: Flow<List<MetadataPlaylist>> = stateFlow.map { it.playlists }
    val artistsFlow: Flow<List<MetadataArtist.Basic>> = stateFlow.map { it.artists }

    suspend fun saveAlbum(album: MetadataAlbum.Detailed) {
        saveAlbums(listOf(album))
    }

    suspend fun saveAlbums(albums: List<MetadataAlbum.Detailed>) {
        if (albums.isEmpty()) return
        mutate { state ->
            val incomingIds = albums.mapTo(HashSet()) { it.id }
            state.copy(albums = albums + state.albums.filterNot { it.id in incomingIds })
        }
    }

    suspend fun removeAlbums(ids: Set<String>) {
        if (ids.isEmpty()) return
        mutate { state -> state.copy(albums = state.albums.filterNot { it.id in ids }) }
    }

    suspend fun savePlaylist(playlist: MetadataPlaylist) {
        savePlaylists(listOf(playlist))
    }

    suspend fun savePlaylists(playlists: List<MetadataPlaylist>) {
        if (playlists.isEmpty()) return
        mutate { state ->
            val incomingIds = playlists.mapTo(HashSet()) { it.id }
            state.copy(playlists = playlists + state.playlists.filterNot { it.id in incomingIds })
        }
    }

    suspend fun removePlaylists(ids: Set<String>) {
        if (ids.isEmpty()) return
        mutate { state -> state.copy(playlists = state.playlists.filterNot { it.id in ids }) }
    }

    suspend fun saveArtist(artist: MetadataArtist.Basic) {
        saveArtists(listOf(artist))
    }

    suspend fun saveArtists(artists: List<MetadataArtist.Basic>) {
        if (artists.isEmpty()) return
        mutate { state ->
            val incomingIds = artists.mapTo(HashSet()) { it.id }
            state.copy(artists = artists + state.artists.filterNot { it.id in incomingIds })
        }
    }

    suspend fun removeArtists(ids: Set<String>) {
        if (ids.isEmpty()) return
        mutate { state -> state.copy(artists = state.artists.filterNot { it.id in ids }) }
    }

    private suspend fun mutate(transform: (LocalSavedCollectionsState) -> LocalSavedCollectionsState) {
        store.edit { prefs ->
            val current = decodeState(prefs[DatabaseKeys.LOCAL_SAVED_COLLECTIONS_STATE_KEY])
            prefs[DatabaseKeys.LOCAL_SAVED_COLLECTIONS_STATE_KEY] = json.encodeToString(transform(current))
        }
    }

    private fun decodeState(raw: String?): LocalSavedCollectionsState =
        raw?.let {
            runCatching { json.decodeFromString<LocalSavedCollectionsState>(it) }.getOrNull()
        } ?: LocalSavedCollectionsState()
}
