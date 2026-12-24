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

package org.spotube.spotube.modules.library

import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.plugin_interfaces.plugin_apis.metadata.user.MetadataUser
import org.spotube.spotube.modules.library.local.LocalSavedCollectionsRepository
import org.spotube.spotube.modules.plugin.PluginManager
import io.github.reactivecircus.cache4k.Cache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.library_removed_from_library
import spotube.composeapp.generated.resources.library_saved_device
import spotube.composeapp.generated.resources.library_saved_online

enum class LibrarySaveResult {
    SavedOnline,
    SavedOnDevice,
    Removed;

    suspend fun toastMessage(): String = when (this) {
        SavedOnline -> getString(Res.string.library_saved_online)
        SavedOnDevice -> getString(Res.string.library_saved_device)
        Removed -> getString(Res.string.library_removed_from_library)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryRepository(
    val pluginManager: PluginManager,
    private val localSavedCollections: LocalSavedCollectionsRepository? = null
) {
    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    val plugin
        get() = pluginManager.selectedMetadataPlugin.value

    private val playlistCache =
        Cache.Builder<PaginationStrategy, PaginationResult<MetadataPlaylist>>().build()
    private val albumCache =
        Cache.Builder<PaginationStrategy, PaginationResult<MetadataAlbum.Detailed>>().build()
    private val artistCache =
        Cache.Builder<PaginationStrategy, PaginationResult<MetadataArtist.Detailed>>().build()

    private val onlineSavedPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    private val localSavedPlaylistIds = MutableStateFlow<Set<String>>(emptySet())
    val savedPlaylistIdsFlow: StateFlow<Set<String>> =
        combine(onlineSavedPlaylistIds, localSavedPlaylistIds) { online, local -> online + local }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    private val onlineSavedAlbumIds = MutableStateFlow<Set<String>>(emptySet())
    private val localSavedAlbumIds = MutableStateFlow<Set<String>>(emptySet())
    val savedAlbumIdsFlow: StateFlow<Set<String>> =
        combine(onlineSavedAlbumIds, localSavedAlbumIds) { online, local -> online + local }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    private val onlineSavedArtistIds = MutableStateFlow<Set<String>>(emptySet())
    private val localSavedArtistIds = MutableStateFlow<Set<String>>(emptySet())
    val savedArtistIdsFlow: StateFlow<Set<String>> =
        combine(onlineSavedArtistIds, localSavedArtistIds) { online, local -> online + local }
            .stateIn(scope, SharingStarted.Eagerly, emptySet())

    val localSavedAlbumsFlow: Flow<List<MetadataAlbum.Detailed>> =
        localSavedCollections?.albumsFlow ?: flowOf(emptyList())
    val localSavedPlaylistsFlow: Flow<List<MetadataPlaylist>> =
        localSavedCollections?.playlistsFlow ?: flowOf(emptyList())
    val localSavedArtistsFlow: Flow<List<MetadataArtist.Basic>> =
        localSavedCollections?.artistsFlow ?: flowOf(emptyList())

    private val localLoaded = CompletableDeferred<Unit>()

    init {
        if (localSavedCollections == null) {
            localLoaded.complete(Unit)
        } else {
            scope.launch {
                localSavedCollections.stateFlow.collect { state ->
                    localSavedAlbumIds.value = state.albums.mapTo(HashSet()) { it.id }
                    localSavedPlaylistIds.value = state.playlists.mapTo(HashSet()) { it.id }
                    localSavedArtistIds.value = state.artists.mapTo(HashSet()) { it.id }
                    if (!localLoaded.isCompleted) localLoaded.complete(Unit)
                }
            }
        }
        scope.launch {
            pluginManager.selectedMetadataPlugin
                .filterNotNull()
                .flatMapLatest { it.loggedInFlow }
                .distinctUntilChanged()
                .collect { loggedIn ->
                    isLoggedIn = loggedIn
                    invalidateCaches()
                }
        }
    }

    private var isLoggedIn: Boolean = false

    private val authPlugin get() = if (isLoggedIn) plugin else null

    fun invalidateCaches() {
        playlistCache.invalidateAll()
        albumCache.invalidateAll()
        artistCache.invalidateAll()
        onlineSavedPlaylistIds.value = emptySet()
        onlineSavedAlbumIds.value = emptySet()
        onlineSavedArtistIds.value = emptySet()
    }

    suspend fun savedPlaylists(paginationStrategy: PaginationStrategy? = null) =
        authPlugin?.let { plugin ->
            playlistCache.get(
                key = paginationStrategy ?: PaginationStrategy.Offset(0, 20)
            ) {
                pluginManager.withScope {
                    plugin.use {
                        val result = metadataPlaylistAPI.savedPlaylists(paginationStrategy)
                        onlineSavedPlaylistIds.value += result.items.map { it.id }.toSet()
                        result
                    }
                }
            }
        }

    suspend fun savedAlbums(paginationStrategy: PaginationStrategy? = null) =
        authPlugin?.let { plugin ->
            albumCache.get(
                key = paginationStrategy ?: PaginationStrategy.Offset(0, 20)
            ) {
                pluginManager.withScope {
                    plugin.use {
                        val result = metadataAlbumAPI.savedAlbums(paginationStrategy)
                        onlineSavedAlbumIds.value += result.items.map { it.id }.toSet()
                        result
                    }
                }
            }
        }

    suspend fun savedArtists(paginationStrategy: PaginationStrategy? = null) =
        authPlugin?.let { plugin ->
            artistCache.get(
                key = paginationStrategy ?: PaginationStrategy.Offset(0, 20)
            ) {
                pluginManager.withScope {
                    plugin.use {
                        val result = metadataArtistAPI.savedArtists(paginationStrategy)
                        onlineSavedArtistIds.value += result.items.map { it.id }.toSet()
                        result
                    }
                }
            }
        }

    suspend fun isSavedPlaylists(ids: List<String>): List<Boolean> {
        localLoaded.await()
        val unknownIds = ids.filterNot {
            onlineSavedPlaylistIds.value.contains(it) || localSavedPlaylistIds.value.contains(it)
        }

        if (unknownIds.isEmpty()) {
            return ids.map { true }
        }

        val unknownStates = authPlugin?.let { plugin ->
            val savedStates = pluginManager.withScope {
                plugin.use {
                    metadataPlaylistAPI.isSavedPlaylists(unknownIds)
                }
            }
            val savedIds = unknownIds.filterIndexed { index, _ ->
                savedStates.getOrNull(index) == true
            }.toSet()
            onlineSavedPlaylistIds.value += savedIds
            savedStates
        } ?: unknownIds.map { false }

        return ids.map { id ->
            onlineSavedPlaylistIds.value.contains(id) ||
                localSavedPlaylistIds.value.contains(id) ||
                unknownStates.getOrNull(unknownIds.indexOf(id)) ?: false
        }
    }

    suspend fun savePlaylists(ids: List<String>) {
        authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataPlaylistAPI.savePlaylists(ids)
                }
            }
            playlistCache.invalidateAll()
            onlineSavedPlaylistIds.value += ids.toSet()
        }
    }

    suspend fun removeSavedPlaylists(ids: List<String>) {
        localLoaded.await()
        val localSet = ids.toSet()
        if (localSavedPlaylistIds.value.any { it in localSet }) {
            localSavedCollections?.removePlaylists(localSet)
            localSavedPlaylistIds.value -= localSet
        }
        authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataPlaylistAPI.removeSavedPlaylists(ids)
                }
            }
            playlistCache.invalidateAll()
            onlineSavedPlaylistIds.value -= localSet
        }
    }

    suspend fun isSavedAlbums(ids: List<String>): List<Boolean> {
        localLoaded.await()
        val unknownIds = ids.filterNot {
            onlineSavedAlbumIds.value.contains(it) || localSavedAlbumIds.value.contains(it)
        }

        if (unknownIds.isEmpty()) {
            return ids.map { true }
        }

        val unknownStates = authPlugin?.let { plugin ->
            val savedStates = pluginManager.withScope {
                plugin.use {
                    metadataAlbumAPI.isSavedAlbums(unknownIds)
                }
            }
            val savedIds = unknownIds.filterIndexed { index, _ ->
                savedStates.getOrNull(index) == true
            }.toSet()
            onlineSavedAlbumIds.value += savedIds
            savedStates
        } ?: unknownIds.map { false }

        return ids.map { id ->
            onlineSavedAlbumIds.value.contains(id) ||
                localSavedAlbumIds.value.contains(id) ||
                unknownStates.getOrNull(unknownIds.indexOf(id)) ?: false
        }
    }

    suspend fun saveAlbums(ids: List<String>) {
        authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataAlbumAPI.saveAlbums(ids)
                }
            }
            albumCache.invalidateAll()
            onlineSavedAlbumIds.value += ids.toSet()
        }
    }

    suspend fun removeSavedAlbums(ids: List<String>) {
        localLoaded.await()
        val localSet = ids.toSet()
        if (localSavedAlbumIds.value.any { it in localSet }) {
            localSavedCollections?.removeAlbums(localSet)
            localSavedAlbumIds.value -= localSet
        }
        authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataAlbumAPI.removeSavedAlbums(ids)
                }
            }
            albumCache.invalidateAll()
            onlineSavedAlbumIds.value -= localSet
        }
    }

    suspend fun isSavedArtists(ids: List<String>): List<Boolean> {
        localLoaded.await()
        val unknownIds = ids.filterNot {
            onlineSavedArtistIds.value.contains(it) || localSavedArtistIds.value.contains(it)
        }

        if (unknownIds.isEmpty()) {
            return ids.map { true }
        }

        val unknownStates = authPlugin?.let { plugin ->
            val savedStates = pluginManager.withScope {
                plugin.use {
                    metadataArtistAPI.isSavedArtists(unknownIds)
                }
            }
            val savedIds = unknownIds.filterIndexed { index, _ ->
                savedStates.getOrNull(index) == true
            }.toSet()
            onlineSavedArtistIds.value += savedIds
            savedStates
        } ?: unknownIds.map { false }

        return ids.map { id ->
            onlineSavedArtistIds.value.contains(id) ||
                localSavedArtistIds.value.contains(id) ||
                unknownStates.getOrNull(unknownIds.indexOf(id)) ?: false
        }
    }

    suspend fun saveArtists(ids: List<String>) {
        authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataArtistAPI.saveArtists(ids)
                }
            }
            artistCache.invalidateAll()
            onlineSavedArtistIds.value += ids.toSet()
        }
    }

    suspend fun removeSavedArtists(ids: List<String>) {
        localLoaded.await()
        val localSet = ids.toSet()
        if (localSavedArtistIds.value.any { it in localSet }) {
            localSavedCollections?.removeArtists(localSet)
            localSavedArtistIds.value -= localSet
        }
        authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataArtistAPI.removeSavedArtists(ids)
                }
            }
            artistCache.invalidateAll()
            onlineSavedArtistIds.value -= localSet
        }
    }

    suspend fun toggleSavedAlbum(
        albumId: String,
        album: MetadataAlbum.Detailed? = null
    ): LibrarySaveResult = toggleSavedCollection(
        id = albumId,
        item = album,
        localIds = localSavedAlbumIds,
        checkOnlineOnlySaved = {
            checkOnlineCollectionSaved(
                id = albumId,
                onlineIds = onlineSavedAlbumIds,
                remoteCheck = { metadataAlbumAPI.isSavedAlbums(listOf(albumId)) }
            )
        },
        saveOnline = { saveAlbums(listOf(albumId)) },
        removeOnline = {
            authPlugin?.let { plugin ->
                pluginManager.withScope { plugin.use { metadataAlbumAPI.removeSavedAlbums(listOf(albumId)) } }
            }
            albumCache.invalidateAll()
            onlineSavedAlbumIds.value -= albumId
        },
        saveLocal = { localSavedCollections?.saveAlbum(it) },
        removeLocal = { localSavedCollections?.removeAlbums(setOf(albumId)) }
    )

    suspend fun toggleSavedPlaylist(
        playlistId: String,
        playlist: MetadataPlaylist? = null
    ): LibrarySaveResult = toggleSavedCollection(
        id = playlistId,
        item = playlist,
        localIds = localSavedPlaylistIds,
        checkOnlineOnlySaved = {
            checkOnlineCollectionSaved(
                id = playlistId,
                onlineIds = onlineSavedPlaylistIds,
                remoteCheck = { metadataPlaylistAPI.isSavedPlaylists(listOf(playlistId)) }
            )
        },
        saveOnline = { savePlaylists(listOf(playlistId)) },
        removeOnline = {
            authPlugin?.let { plugin ->
                pluginManager.withScope { plugin.use { metadataPlaylistAPI.removeSavedPlaylists(listOf(playlistId)) } }
            }
            playlistCache.invalidateAll()
            onlineSavedPlaylistIds.value -= playlistId
        },
        saveLocal = { localSavedCollections?.savePlaylist(it) },
        removeLocal = { localSavedCollections?.removePlaylists(setOf(playlistId)) }
    )

    suspend fun toggleSavedArtist(
        artistId: String,
        artist: MetadataArtist.Basic? = null
    ): LibrarySaveResult = toggleSavedCollection(
        id = artistId,
        item = artist,
        localIds = localSavedArtistIds,
        checkOnlineOnlySaved = {
            checkOnlineCollectionSaved(
                id = artistId,
                onlineIds = onlineSavedArtistIds,
                remoteCheck = { metadataArtistAPI.isSavedArtists(listOf(artistId)) }
            )
        },
        saveOnline = { saveArtists(listOf(artistId)) },
        removeOnline = {
            authPlugin?.let { plugin ->
                pluginManager.withScope { plugin.use { metadataArtistAPI.removeSavedArtists(listOf(artistId)) } }
            }
            artistCache.invalidateAll()
            onlineSavedArtistIds.value -= artistId
        },
        saveLocal = { localSavedCollections?.saveArtist(it) },
        removeLocal = { localSavedCollections?.removeArtists(setOf(artistId)) }
    )

    private suspend fun checkOnlineCollectionSaved(
        id: String,
        onlineIds: MutableStateFlow<Set<String>>,
        remoteCheck: suspend org.spotube.spotube.core.zipline.PluginServiceScope.() -> List<Boolean>
    ): Boolean {
        val plugin = authPlugin ?: return false
        if (id in onlineIds.value) return true
        val isSavedRemotely = runCatching {
            pluginManager.withScope { plugin.use { remoteCheck() } }.firstOrNull() == true
        }.getOrDefault(false)
        if (isSavedRemotely) onlineIds.value += id
        return isSavedRemotely
    }

    private suspend fun <T : Any> toggleSavedCollection(
        id: String,
        item: T?,
        localIds: MutableStateFlow<Set<String>>,
        checkOnlineOnlySaved: suspend () -> Boolean,
        saveOnline: suspend () -> Unit,
        removeOnline: suspend () -> Unit,
        saveLocal: suspend (T) -> Unit,
        removeLocal: suspend () -> Unit
    ): LibrarySaveResult {
        localLoaded.await()
        val isLocal = id in localIds.value
        val isOnline = checkOnlineOnlySaved()
        if (isLocal || isOnline) {
            if (isOnline) removeOnline()
            if (isLocal) {
                removeLocal()
                localIds.value -= id
            }
            return LibrarySaveResult.Removed
        }

        val hasAuth = authPlugin != null
        var onlineError: Throwable? = null
        if (hasAuth) {
            val onlineAttempt = runCatching { saveOnline() }
            if (onlineAttempt.isSuccess) return LibrarySaveResult.SavedOnline
            onlineError = onlineAttempt.exceptionOrNull()
        }

        val target = item ?: throw (onlineError ?: IllegalStateException("Details not loaded yet"))
        localSavedCollections ?: throw (onlineError ?: IllegalStateException("Sign in required"))
        saveLocal(target)
        localIds.value += id
        return LibrarySaveResult.SavedOnDevice
    }

    suspend fun currentUser(): MetadataUser? {
        return authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataUserAPI.getUser("")
                }
            }
        }
    }

    suspend fun createPlaylist(
        name: String,
        description: String?,
        isPublic: Boolean,
        isCollaborating: Boolean,
        imageBase64: String,
        trackIds: List<String>): MetadataPlaylist? {
        return authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    val result = metadataPlaylistAPI.createPlaylist(
                        name = name,
                        description = description,
                        isPublic = isPublic,
                        isCollaborating = isCollaborating,
                        imageBase64 = imageBase64,
                        trackIds = trackIds)
                    playlistCache.invalidateAll()
                    onlineSavedPlaylistIds.value += result.id
                    result
                }
            }
        }
    }

    suspend fun updatePlaylist(
        id: String,
        name: String?,
        description: String?,
        isPublic: Boolean?,
        isCollaborating: Boolean?,
        imageBase64: String?,
        trackIds: List<String>?): MetadataPlaylist? {
        return authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    val result = metadataPlaylistAPI.updatePlaylist(
                        id = id,
                        name = name,
                        description = description,
                        isPublic = isPublic,
                        isCollaborating = isCollaborating,
                        imageBase64 = imageBase64,
                        trackIds = trackIds)
                    playlistCache.invalidateAll()
                    result
                }
            }
        }
    }

    suspend fun addTracksToPlaylist(playlistId: String, trackIds: List<String>) {
        authPlugin?.let { plugin ->
            pluginManager.withScope {
                plugin.use {
                    metadataPlaylistAPI.addTracksToPlaylist(playlistId, trackIds)
                }
            }
            playlistCache.invalidateAll()
        }
    }
}
