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

package org.spotube.spotube.modules.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSearchResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSupportedSearchType
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.plugin_interfaces.plugin_apis.metadata.user.MetadataUser
import org.spotube.spotube.core.db.Database
import org.spotube.spotube.core.di.injectLogger
import org.koin.core.component.KoinComponent
import org.spotube.spotube.modules.library.LibraryRepository
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.podcast.PodcastRepository
import org.spotube.spotube.modules.podcast.PodcastShow
import org.spotube.spotube.modules.podcast.isSafeHttpUrl
import org.spotube.spotube.modules.saved_tracks.SavedTracksRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.podcasts_search_error
import spotube.composeapp.generated.resources.search_error_capabilities
import spotube.composeapp.generated.resources.search_error_search
import spotube.composeapp.generated.resources.search_error_tracks
import spotube.composeapp.generated.resources.search_error_albums
import spotube.composeapp.generated.resources.search_error_artists
import spotube.composeapp.generated.resources.search_error_playlists
import spotube.composeapp.generated.resources.search_error_users

enum class SearchTab {
    ALL,
    TRACK,
    PODCAST,
    PLAYLIST,
    ALBUM,
    ARTIST,
    USER,
}

internal fun buildSearchTabs(supportedTypes: List<MetadataSupportedSearchType>): List<SearchTab> {
    if (supportedTypes.isEmpty()) return listOf(SearchTab.PODCAST)
    return buildList {
        if (MetadataSupportedSearchType.ALL in supportedTypes) add(SearchTab.ALL)
        if (MetadataSupportedSearchType.TRACK in supportedTypes) add(SearchTab.TRACK)
        // Always keep Podcasts near the front so users find them without scrolling the tab strip.
        add(SearchTab.PODCAST)
        if (MetadataSupportedSearchType.PLAYLIST in supportedTypes) add(SearchTab.PLAYLIST)
        if (MetadataSupportedSearchType.ALBUM in supportedTypes) add(SearchTab.ALBUM)
        if (MetadataSupportedSearchType.ARTIST in supportedTypes) add(SearchTab.ARTIST)
        if (MetadataSupportedSearchType.USER in supportedTypes) add(SearchTab.USER)
    }
}

data class SearchPagedState<T>(
    val items: List<T> = emptyList(),
    val nextPagination: PaginationStrategy? = null,
    val hasNextPage: Boolean = true,
    val isLoading: Boolean = false,
    val error: String? = null)

data class SearchScreenState(
    val query: String = "",
    val supportedSearchTypes: List<MetadataSupportedSearchType> = emptyList(),
    val tabs: List<SearchTab> = listOf(SearchTab.PODCAST),
    val selectedTab: SearchTab = SearchTab.PODCAST,
    val hasMetadataPlugin: Boolean = false,
    val metadataPluginError: String? = null,
    val isLoadingSearchTypes: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val tracks: SearchPagedState<MetadataTrack> = SearchPagedState(),
    val albums: SearchPagedState<MetadataAlbum.Basic> = SearchPagedState(),
    val artists: SearchPagedState<MetadataArtist.Basic> = SearchPagedState(),
    val playlists: SearchPagedState<MetadataPlaylist> = SearchPagedState(),
    val users: SearchPagedState<MetadataUser> = SearchPagedState(),
    val podcasts: SearchPagedState<PodcastShow> = SearchPagedState(),
    val podcastsLastQuery: String = "",
    val subscribedPodcastUrls: Set<String> = emptySet()) {
    val recentSearchSuggestions: List<String>
        get() = if (query.isBlank()) {
            recentSearches
        } else {
            recentSearches.filter { it.contains(query, ignoreCase = true) }
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SearchScreenViewModel(
    private val repository: SearchRepository,
    private val savedTracksRepository: SavedTracksRepository,
    private val libraryRepository: LibraryRepository,
    private val podcastRepository: PodcastRepository,
    private val pluginManager: PluginManager,
    private val database: Database) : ViewModel(), KoinComponent {
    companion object {
        private val RECENT_SEARCHES_KEY = stringPreferencesKey("recent_searches")
        private val SEARCH_TYPES_ORDER = listOf(
            MetadataSupportedSearchType.ALL,
            MetadataSupportedSearchType.TRACK,
            MetadataSupportedSearchType.PLAYLIST,
            MetadataSupportedSearchType.ALBUM,
            MetadataSupportedSearchType.ARTIST,
            MetadataSupportedSearchType.USER)
        private const val QUERY_DEBOUNCE_MS = 350L
        private const val RECENT_SEARCHES_LIMIT = 12
        private const val TRACK_PAGE_SIZE = 20
        private const val ALL_ROW_PAGE_SIZE = 12
        private const val MIN_PODCAST_QUERY_LENGTH = 2
    }

    private val logger by injectLogger<SearchScreenViewModel>()

    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(SearchScreenState())
    val state: StateFlow<SearchScreenState> = _state.asStateFlow()

    private val _currentUserId = MutableStateFlow<String?>(null)
    val currentUserId: StateFlow<String?> = _currentUserId.asStateFlow()

    private var queryJob: Job? = null
    private var capabilitiesJob: Job? = null
    private var userSelectedTab = false
    private val subscriptionMutex = Mutex()

    init {
        viewModelScope.launch {
            database.settingsDataStore.data.collect { preferences ->
                val recent = parseRecentSearches(preferences[RECENT_SEARCHES_KEY])
                _state.value = _state.value.copy(recentSearches = recent)
            }
        }

        viewModelScope.launch {
            podcastRepository.subscriptionsFlow.collect { shows ->
                _state.value = _state.value.copy(
                    subscribedPodcastUrls = shows.mapTo(hashSetOf()) { it.feedUrl }
                )
            }
        }

        viewModelScope.launch {
            pluginManager.selectedMetadataPlugin
                .flatMapLatest { plugin ->
                    plugin?.loggedInFlow?.map { plugin.pluginId to it } ?: flowOf(null)
                }
                .distinctUntilChanged()
                .collect { activePlugin ->
                    if (activePlugin == null) {
                        capabilitiesJob?.cancel()
                        _state.value = _state.value.copy(
                            hasMetadataPlugin = false,
                            metadataPluginError = null,
                            isLoadingSearchTypes = false,
                            supportedSearchTypes = emptyList(),
                            tabs = listOf(SearchTab.PODCAST),
                            selectedTab = SearchTab.PODCAST,
                            tracks = SearchPagedState(),
                            albums = SearchPagedState(),
                            artists = SearchPagedState(),
                            playlists = SearchPagedState(),
                            users = SearchPagedState(),
                        )
                        _currentUserId.value = null
                    } else {
                        _state.value = _state.value.copy(
                            hasMetadataPlugin = true,
                            metadataPluginError = null,
                        )
                        loadSupportedSearchTypes()
                        launch { loadCurrentUser() }
                    }
                }
        }
    }

    private suspend fun loadCurrentUser() {
        runCatching {
            _currentUserId.value = libraryRepository.currentUser()?.id
        }.onFailure { e ->
            if (e is CancellationException) throw e
            logger.e(e) { "Failed to load current user" }
        }
    }

    fun onQueryChange(query: String) {
        if (query == _state.value.query) return
        _state.value = _state.value.copy(query = query)
        queryJob?.cancel()
        if (query.isBlank()) {
            clearMusicAndPodcastResults()
            return
        }
        queryJob = viewModelScope.launch {
            delay(QUERY_DEBOUNCE_MS)
            refreshCurrentSelection(reset = true)
        }
    }

    fun submitSearch(rawQuery: String = _state.value.query) {
        val trimmed = rawQuery.trim()
        _state.value = _state.value.copy(query = rawQuery)
        queryJob?.cancel()
        if (trimmed.isBlank()) {
            clearMusicAndPodcastResults()
            return
        }
        viewModelScope.launch {
            runCatching { saveRecentSearch(trimmed) }
                .onFailure { if (it is CancellationException) throw it }
        }
        queryJob = viewModelScope.launch {
            refreshCurrentSelection(reset = true)
        }
    }

    fun applyRecentSearch(query: String) {
        submitSearch(query)
    }

    fun clearQuery() {
        queryJob?.cancel()
        _state.value = _state.value.copy(
            query = "",
            tracks = SearchPagedState(),
            albums = SearchPagedState(),
            artists = SearchPagedState(),
            playlists = SearchPagedState(),
            users = SearchPagedState(),
            podcasts = SearchPagedState(),
            podcastsLastQuery = "")
    }

    private fun clearMusicAndPodcastResults() {
        _state.value = _state.value.copy(
            tracks = SearchPagedState(),
            albums = SearchPagedState(),
            artists = SearchPagedState(),
            playlists = SearchPagedState(),
            users = SearchPagedState(),
            podcasts = SearchPagedState(),
            podcastsLastQuery = "")
    }

    fun clearAllRecentSearches() {
        viewModelScope.launch {
            database.settingsDataStore.edit { preferences ->
                preferences.remove(RECENT_SEARCHES_KEY)
            }
        }
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch {
            val current = _state.value.recentSearches
            val updated = current.filterNot { it.equals(query, ignoreCase = true) }
            persistRecentSearches(updated)
        }
    }

    fun onTabSelected(tab: SearchTab) {
        if (tab !in _state.value.tabs) return
        userSelectedTab = true
        val trimmedQuery = _state.value.query.trim()
        val keepPodcasts = tab == SearchTab.PODCAST &&
            trimmedQuery.isNotEmpty() &&
            _state.value.podcastsLastQuery == trimmedQuery &&
            (_state.value.podcasts.items.isNotEmpty() || _state.value.podcasts.isLoading)
        _state.value = _state.value.copy(
            selectedTab = tab,
            tracks = SearchPagedState(),
            albums = SearchPagedState(),
            artists = SearchPagedState(),
            playlists = SearchPagedState(),
            users = SearchPagedState(),
            podcasts = if (keepPodcasts) _state.value.podcasts else SearchPagedState(),
            podcastsLastQuery = if (keepPodcasts) _state.value.podcastsLastQuery else "")
        if (trimmedQuery.isNotBlank() && !keepPodcasts) {
            queryJob?.cancel()
            queryJob = viewModelScope.launch {
                refreshCurrentSelection(reset = true)
            }
        }
    }

    fun retryCurrentSearch() {
        val current = _state.value
        if (current.hasMetadataPlugin && current.supportedSearchTypes.isEmpty()) {
            loadSupportedSearchTypes()
            if (current.selectedTab == SearchTab.PODCAST && current.query.isNotBlank()) {
                queryJob?.cancel()
                queryJob = viewModelScope.launch { loadPodcasts() }
            }
            return
        }
        if (current.query.isBlank()) return
        queryJob?.cancel()
        queryJob = viewModelScope.launch {
            refreshCurrentSelection(reset = true)
        }
    }

    fun togglePodcastSubscription(show: PodcastShow) {
        viewModelScope.launch {
            subscriptionMutex.withLock {
                val current = podcastRepository.subscriptionsFlow.first()
                if (current.any { it.feedUrl == show.feedUrl }) {
                    podcastRepository.unsubscribe(show.feedUrl)
                } else {
                    podcastRepository.subscribe(show)
                }
            }
        }
    }

    fun loadNextTracks() {
        val current = _state.value
        if (current.query.isBlank()) return
        if (current.tracks.isLoading || current.tracks.nextPagination == null) return

        viewModelScope.launch {
            loadTracks(reset = false)
        }
    }

    fun loadNextAlbums() {
        val current = _state.value
        if (current.query.isBlank()) return
        if (current.albums.isLoading || current.albums.nextPagination == null) return

        viewModelScope.launch {
            loadAlbums(reset = false)
        }
    }

    fun loadNextArtists() {
        val current = _state.value
        if (current.query.isBlank()) return
        if (current.artists.isLoading || current.artists.nextPagination == null) return

        viewModelScope.launch {
            loadArtists(reset = false)
        }
    }

    fun loadNextPlaylists() {
        val current = _state.value
        if (current.query.isBlank()) return
        if (current.playlists.isLoading || current.playlists.nextPagination == null) return

        viewModelScope.launch {
            loadPlaylists(reset = false)
        }
    }

    fun loadNextUsers() {
        val current = _state.value
        if (current.query.isBlank()) return
        if (current.users.isLoading || current.users.nextPagination == null) return

        viewModelScope.launch {
            loadUsers(reset = false)
        }
    }

    private fun loadSupportedSearchTypes() {
        capabilitiesJob?.cancel()
        capabilitiesJob = viewModelScope.launch {
            _state.value = _state.value.copy(isLoadingSearchTypes = true, metadataPluginError = null)
            runCatching {
                repository.loadSupportedSearchTypes()
            }.onSuccess { supportedTypes ->
                val ordered = SEARCH_TYPES_ORDER.filter { it in supportedTypes }
                val tabs = buildSearchTabs(ordered)
                val currentTab = _state.value.selectedTab
                val nextTab = when {
                    userSelectedTab && currentTab in tabs -> currentTab
                    SearchTab.ALL in tabs -> SearchTab.ALL
                    else -> tabs.first()
                }

                _state.value = _state.value.copy(
                    supportedSearchTypes = ordered,
                    tabs = tabs,
                    selectedTab = nextTab,
                    metadataPluginError = null,
                    isLoadingSearchTypes = false)

                if (_state.value.query.isNotBlank()) {
                    refreshCurrentSelection(reset = true)
                }
            }.onFailure {
                if (it is CancellationException) throw it
                _state.value = _state.value.copy(
                    isLoadingSearchTypes = false,
                    supportedSearchTypes = emptyList(),
                    tabs = listOf(SearchTab.PODCAST),
                    selectedTab = SearchTab.PODCAST,
                    metadataPluginError = it.message ?: getString(Res.string.search_error_capabilities))
            }
        }
    }

    private suspend fun refreshCurrentSelection(reset: Boolean) {
        val current = _state.value
        if (current.query.isBlank()) {
            clearMusicAndPodcastResults()
            return
        }

        when (current.selectedTab) {
            SearchTab.ALL -> loadAll(reset = reset)
            SearchTab.TRACK -> loadTracks(reset = reset)
            SearchTab.PODCAST -> loadPodcasts()
            SearchTab.ALBUM -> loadAlbums(reset = reset)
            SearchTab.ARTIST -> loadArtists(reset = reset)
            SearchTab.PLAYLIST -> loadPlaylists(reset = reset)
            SearchTab.USER -> loadUsers(reset = reset)
        }
    }

    private suspend fun loadAll(reset: Boolean) = coroutineScope {
        if (!reset) return@coroutineScope

        val query = _state.value.query.trim()
        val expectedTab = _state.value.selectedTab
        val supported = _state.value.supportedSearchTypes

        _state.value = _state.value.copy(
            tracks = SearchPagedState(isLoading = true),
            albums = SearchPagedState(isLoading = true),
            artists = SearchPagedState(isLoading = true),
            playlists = SearchPagedState(isLoading = true),
            users = SearchPagedState(isLoading = true))

        // Fetch podcasts alongside music so users discover shows straight from the All tab.
        val podcastJob = launch { loadPodcasts(forAllTab = true) }

        if (MetadataSupportedSearchType.ALL in supported) {
            runCatching {
                repository.searchAll(query)
            }.onSuccess { results ->
                val tracks = results.filterIsInstance<MetadataSearchResult.Track>().map { it.data }
                val playlists = results.filterIsInstance<MetadataSearchResult.Playlist>().map { it.data }
                val albums = results.filterIsInstance<MetadataSearchResult.Album>().map { it.data }
                val artists = results.filterIsInstance<MetadataSearchResult.Artist>().map { it.data }
                val users = results.filterIsInstance<MetadataSearchResult.User>().map { it.data }

                val trackSubset = tracks.take(TRACK_PAGE_SIZE)
                try {
                    savedTracksRepository.isSavedTracks(trackSubset.map { it.id })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logger.w(e) { "Failed to check saved state for search results" }
                }

                if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                    return@onSuccess
                }

                _state.value = _state.value.copy(
                    tracks = SearchPagedState(
                        items = trackSubset,
                        nextPagination = null,
                        hasNextPage = false,
                        isLoading = false),
                    playlists = SearchPagedState(
                        items = playlists.take(ALL_ROW_PAGE_SIZE),
                        nextPagination = null,
                        hasNextPage = false,
                        isLoading = false),
                    albums = SearchPagedState(
                        items = albums.take(ALL_ROW_PAGE_SIZE),
                        nextPagination = null,
                        hasNextPage = false,
                        isLoading = false),
                    artists = SearchPagedState(
                        items = artists.take(ALL_ROW_PAGE_SIZE),
                        nextPagination = null,
                        hasNextPage = false,
                        isLoading = false),
                    users = SearchPagedState(
                        items = users.take(ALL_ROW_PAGE_SIZE),
                        nextPagination = null,
                        hasNextPage = false,
                        isLoading = false))
            }.onFailure {
                if (it is CancellationException) throw it
                if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                    return@onFailure
                }
                val message = it.message ?: getString(Res.string.search_error_search)
                _state.value = _state.value.copy(
                    tracks = SearchPagedState(isLoading = false, error = message),
                    playlists = SearchPagedState(isLoading = false, error = message),
                    albums = SearchPagedState(isLoading = false, error = message),
                    artists = SearchPagedState(isLoading = false, error = message),
                    users = SearchPagedState(isLoading = false, error = message))
            }
            podcastJob.join()
            return@coroutineScope
        }

        val jobs = mutableListOf<Job>(podcastJob)
        if (MetadataSupportedSearchType.TRACK in supported) jobs += launch { loadTracks(reset = true) }
        if (MetadataSupportedSearchType.ALBUM in supported) jobs += launch { loadAlbums(reset = true) }
        if (MetadataSupportedSearchType.ARTIST in supported) jobs += launch { loadArtists(reset = true) }
        if (MetadataSupportedSearchType.PLAYLIST in supported) jobs += launch { loadPlaylists(reset = true) }
        if (MetadataSupportedSearchType.USER in supported) jobs += launch { loadUsers(reset = true) }
        jobs.joinAll()

        if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
            return@coroutineScope
        }

        _state.value = _state.value.copy(
            playlists = _state.value.playlists.copy(items = _state.value.playlists.items.take(ALL_ROW_PAGE_SIZE)),
            albums = _state.value.albums.copy(items = _state.value.albums.items.take(ALL_ROW_PAGE_SIZE)),
            artists = _state.value.artists.copy(items = _state.value.artists.items.take(ALL_ROW_PAGE_SIZE)),
            users = _state.value.users.copy(items = _state.value.users.items.take(ALL_ROW_PAGE_SIZE)))
    }

    private suspend fun loadPodcasts(forAllTab: Boolean = false) {
        val query = _state.value.query.trim()
        if (query.length < MIN_PODCAST_QUERY_LENGTH || isSafeHttpUrl(query)) {
            _state.value = _state.value.copy(
                podcasts = SearchPagedState(hasNextPage = false, isLoading = false),
                podcastsLastQuery = "")
            return
        }

        _state.value = _state.value.copy(
            podcasts = SearchPagedState(hasNextPage = false, isLoading = true))

        val result = podcastRepository.search(query)
        val latest = _state.value
        val tabStillRelevant = latest.selectedTab == SearchTab.PODCAST ||
            (forAllTab && latest.selectedTab == SearchTab.ALL)
        if (latest.query.trim() != query || !tabStillRelevant) return

        result.onSuccess { shows ->
            _state.value = _state.value.copy(
                podcasts = SearchPagedState(
                    items = shows,
                    hasNextPage = false,
                    isLoading = false,
                    error = null),
                podcastsLastQuery = query)
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            _state.value = _state.value.copy(
                podcasts = SearchPagedState(
                    hasNextPage = false,
                    isLoading = false,
                    error = throwable.message ?: getString(Res.string.podcasts_search_error)),
                podcastsLastQuery = query)
        }
    }

    private suspend fun loadTracks(reset: Boolean) {
        val currentState = _state.value.tracks
        val query = _state.value.query.trim()
        val expectedTab = _state.value.selectedTab
        val pagination = if (reset) null else currentState.nextPagination ?: return

        _state.value = _state.value.copy(
            tracks = if (reset) {
                SearchPagedState(isLoading = true)
            } else {
                currentState.copy(isLoading = true, error = null)
            }
        )

        runCatching {
            repository.searchTracks(query, pagination)
        }.onSuccess { page ->
            val mergedItems = if (reset) {
                page.items.map { it.data }
            } else {
                _state.value.tracks.items + page.items.map { it.data }
            }

            try {
                savedTracksRepository.isSavedTracks(mergedItems.map { it.id })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.w(e) { "Failed to check saved state for track search results" }
            }

            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onSuccess
            }

            _state.value = _state.value.copy(
                tracks = SearchPagedState(
                    items = mergedItems,
                    nextPagination = page.nextPagination,
                    hasNextPage = page.nextPagination != null,
                    isLoading = false,
                    error = null)
            )
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onFailure
            }
            _state.value = _state.value.copy(
                tracks = _state.value.tracks.copy(
                    isLoading = false,
                    hasNextPage = false,
                    error = throwable.message ?: getString(Res.string.search_error_tracks))
            )
        }
    }

    private suspend fun loadAlbums(reset: Boolean) {
        val currentState = _state.value.albums
        val query = _state.value.query.trim()
        val expectedTab = _state.value.selectedTab
        val pagination = if (reset) null else currentState.nextPagination ?: return

        _state.value = _state.value.copy(
            albums = if (reset) {
                SearchPagedState(isLoading = true)
            } else {
                currentState.copy(isLoading = true, error = null)
            }
        )

        runCatching {
            repository.searchAlbums(query, pagination)
        }.onSuccess { page ->
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onSuccess
            }
            val mergedItems = if (reset) {
                page.items.map { it.data }
            } else {
                _state.value.albums.items + page.items.map { it.data }
            }

            _state.value = _state.value.copy(
                albums = SearchPagedState(
                    items = mergedItems,
                    nextPagination = page.nextPagination,
                    hasNextPage = page.nextPagination != null,
                    isLoading = false,
                    error = null)
            )
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onFailure
            }
            _state.value = _state.value.copy(
                albums = _state.value.albums.copy(
                    isLoading = false,
                    hasNextPage = false,
                    error = throwable.message ?: getString(Res.string.search_error_albums))
            )
        }
    }

    private suspend fun loadArtists(reset: Boolean) {
        val currentState = _state.value.artists
        val query = _state.value.query.trim()
        val expectedTab = _state.value.selectedTab
        val pagination = if (reset) null else currentState.nextPagination ?: return

        _state.value = _state.value.copy(
            artists = if (reset) {
                SearchPagedState(isLoading = true)
            } else {
                currentState.copy(isLoading = true, error = null)
            }
        )

        runCatching {
            repository.searchArtists(query, pagination)
        }.onSuccess { page ->
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onSuccess
            }
            val mergedItems = if (reset) {
                page.items.map { it.data }
            } else {
                _state.value.artists.items + page.items.map { it.data }
            }

            _state.value = _state.value.copy(
                artists = SearchPagedState(
                    items = mergedItems,
                    nextPagination = page.nextPagination,
                    hasNextPage = page.nextPagination != null,
                    isLoading = false,
                    error = null)
            )
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onFailure
            }
            _state.value = _state.value.copy(
                artists = _state.value.artists.copy(
                    isLoading = false,
                    hasNextPage = false,
                    error = throwable.message ?: getString(Res.string.search_error_artists))
            )
        }
    }

    private suspend fun loadPlaylists(reset: Boolean) {
        val currentState = _state.value.playlists
        val query = _state.value.query.trim()
        val expectedTab = _state.value.selectedTab
        val pagination = if (reset) null else currentState.nextPagination ?: return

        _state.value = _state.value.copy(
            playlists = if (reset) {
                SearchPagedState(isLoading = true)
            } else {
                currentState.copy(isLoading = true, error = null)
            }
        )

        runCatching {
            repository.searchPlaylists(query, pagination)
        }.onSuccess { page ->
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onSuccess
            }
            val mergedItems = if (reset) {
                page.items.map { it.data }
            } else {
                _state.value.playlists.items + page.items.map { it.data }
            }

            _state.value = _state.value.copy(
                playlists = SearchPagedState(
                    items = mergedItems,
                    nextPagination = page.nextPagination,
                    hasNextPage = page.nextPagination != null,
                    isLoading = false,
                    error = null)
            )
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onFailure
            }
            _state.value = _state.value.copy(
                playlists = _state.value.playlists.copy(
                    isLoading = false,
                    hasNextPage = false,
                    error = throwable.message ?: getString(Res.string.search_error_playlists))
            )
        }
    }

    private suspend fun loadUsers(reset: Boolean) {
        val currentState = _state.value.users
        val query = _state.value.query.trim()
        val expectedTab = _state.value.selectedTab
        val pagination = if (reset) null else currentState.nextPagination ?: return

        _state.value = _state.value.copy(
            users = if (reset) {
                SearchPagedState(isLoading = true)
            } else {
                currentState.copy(isLoading = true, error = null)
            }
        )

        runCatching {
            repository.searchUsers(query, pagination)
        }.onSuccess { page ->
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onSuccess
            }
            val mergedItems = if (reset) {
                page.items.map { it.data }
            } else {
                _state.value.users.items + page.items.map { it.data }
            }

            _state.value = _state.value.copy(
                users = SearchPagedState(
                    items = mergedItems,
                    nextPagination = page.nextPagination,
                    hasNextPage = page.nextPagination != null,
                    isLoading = false,
                    error = null)
            )
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            if (_state.value.query.trim() != query || _state.value.selectedTab != expectedTab) {
                return@onFailure
            }
            _state.value = _state.value.copy(
                users = _state.value.users.copy(
                    isLoading = false,
                    hasNextPage = false,
                    error = throwable.message ?: getString(Res.string.search_error_users))
            )
        }
    }

    val savedTrackIds
        get() = savedTracksRepository.savedTracksIdsFlow

    fun toggleTrackIsFavorite(trackId: String) {
        viewModelScope.launch {
            val savedIds = savedTrackIds.value
            if (savedIds.contains(trackId)) {
                savedTracksRepository.removeSavedTracks(listOf(trackId))
            } else {
                savedTracksRepository.saveTracks(listOf(trackId))
            }
        }
    }

    private suspend fun saveRecentSearch(query: String) {
        val normalized = query.trim()
        if (normalized.isBlank()) return

        val current = _state.value.recentSearches
        val updated = (listOf(normalized) + current.filterNot { it.equals(normalized, ignoreCase = true) })
            .take(RECENT_SEARCHES_LIMIT)
        persistRecentSearches(updated)
    }

    private suspend fun persistRecentSearches(searches: List<String>) {
        database.settingsDataStore.edit { preferences ->
            if (searches.isEmpty()) {
                preferences.remove(RECENT_SEARCHES_KEY)
            } else {
                preferences[RECENT_SEARCHES_KEY] = json.encodeToString(searches)
            }
        }
    }

    private fun parseRecentSearches(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<String>>(raw)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .take(RECENT_SEARCHES_LIMIT)
        }.getOrDefault(emptyList())
    }
}
