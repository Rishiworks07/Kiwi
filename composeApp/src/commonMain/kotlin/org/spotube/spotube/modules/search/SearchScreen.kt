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


import org.spotube.spotube.core.ui.theming.appBackground
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import com.composeunstyled.currentWindowWidthBreakpoint
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.spotube.millennium.adaptive.WindowBreakpoints
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumCard
import org.spotube.millennium.composables.MillenniumDialog
import org.spotube.millennium.composables.MillenniumDialogBody
import org.spotube.millennium.composables.MillenniumDialogClose
import org.spotube.millennium.composables.MillenniumDialogFooter
import org.spotube.millennium.composables.MillenniumDialogHeader
import org.spotube.millennium.composables.MillenniumDialogTitle
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumMarqueeProgress
import org.spotube.millennium.composables.MillenniumTextField
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSupportedSearchType
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.plugin_interfaces.plugin_apis.metadata.user.MetadataUser
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.jam.JamRole
import org.spotube.spotube.core.jam.JamRoomService
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.core.remote.RemotePlaybackController
import org.spotube.spotube.core.share.ShareService
import org.spotube.spotube.core.ui.component.AlbumCard
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.spotube.core.ui.component.ArtistCard
import org.spotube.spotube.core.ui.component.ErrorDisplay
import org.spotube.spotube.core.ui.component.PlaylistCard
import org.spotube.spotube.core.ui.component.TrackList
import org.spotube.spotube.core.ui.component.TrackOptionsAction
import org.spotube.spotube.core.ui.component.TrackOptionsState
import org.spotube.spotube.core.ui.component.UserCard
import org.spotube.spotube.core.ui.component.cards.PlayableCard
import org.spotube.spotube.core.ui.component.dragScrollable
import org.spotube.spotube.core.ui.misc.SkeletonTree
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.getPlatform
import org.spotube.spotube.isDesktop
import org.spotube.spotube.modules.blacklist.BlacklistRepository
import org.spotube.spotube.modules.downloads.DownloadsViewModel
import org.spotube.spotube.modules.library.LibraryRepository
import org.spotube.spotube.modules.library.playlist.AddToPlaylistPicker
import org.spotube.spotube.modules.podcast.PodcastResultRow
import org.spotube.spotube.modules.podcast.PodcastShow
import org.spotube.spotube.modules.podcast.PodcastShowCard
import org.spotube.spotube.modules.podcast.isSafeHttpUrl
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.spotube.spotube.resources.iconsax.FluentDismiss
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxHeadphone
import org.spotube.spotube.resources.iconsax.IconsaxSearch
import org.spotube.spotube.resources.iconsax.IconsaxSearchBroken
import org.spotube.spotube.resources.iconsax.InconsaxClock
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.common_cancel
import spotube.composeapp.generated.resources.common_close_dialog
import spotube.composeapp.generated.resources.common_retry
import spotube.composeapp.generated.resources.library_tab_albums
import spotube.composeapp.generated.resources.library_tab_artists
import spotube.composeapp.generated.resources.library_tab_playlists
import spotube.composeapp.generated.resources.podcasts_no_results
import spotube.composeapp.generated.resources.podcasts_open_feed
import spotube.composeapp.generated.resources.podcasts_search_placeholder
import spotube.composeapp.generated.resources.search_clear_history_confirm
import spotube.composeapp.generated.resources.search_clear_history_message
import spotube.composeapp.generated.resources.search_clear_history_short
import spotube.composeapp.generated.resources.search_clear_history_title
import spotube.composeapp.generated.resources.search_clear_query
import spotube.composeapp.generated.resources.search_loading_albums
import spotube.composeapp.generated.resources.search_loading_artists
import spotube.composeapp.generated.resources.search_loading_playlists
import spotube.composeapp.generated.resources.search_loading_podcasts
import spotube.composeapp.generated.resources.search_loading_tracks
import spotube.composeapp.generated.resources.search_loading_users
import spotube.composeapp.generated.resources.search_music_plugin_hint
import spotube.composeapp.generated.resources.search_no_albums
import spotube.composeapp.generated.resources.search_no_artists
import spotube.composeapp.generated.resources.search_no_playlists
import spotube.composeapp.generated.resources.search_no_results
import spotube.composeapp.generated.resources.search_no_search_types
import spotube.composeapp.generated.resources.search_no_users
import spotube.composeapp.generated.resources.search_open_plugins
import spotube.composeapp.generated.resources.search_placeholder_all
import spotube.composeapp.generated.resources.search_recent_title
import spotube.composeapp.generated.resources.search_remove_recent
import spotube.composeapp.generated.resources.search_results_title
import spotube.composeapp.generated.resources.search_searching
import spotube.composeapp.generated.resources.search_section_podcasts
import spotube.composeapp.generated.resources.search_section_tracks
import spotube.composeapp.generated.resources.search_section_users
import spotube.composeapp.generated.resources.search_see_all
import spotube.composeapp.generated.resources.search_start_typing
import spotube.composeapp.generated.resources.search_start_typing_podcasts
import spotube.composeapp.generated.resources.search_start_typing_tracks
import spotube.composeapp.generated.resources.search_tab_all
import spotube.composeapp.generated.resources.search_warm_antennas
import spotube.composeapp.generated.resources.search_warm_cosmos
import spotube.composeapp.generated.resources.search_warm_crates
import spotube.composeapp.generated.resources.search_warm_music_gods
import spotube.composeapp.generated.resources.search_warm_records
import spotube.composeapp.generated.resources.search_warm_speakers
import spotube.composeapp.generated.resources.search_warm_vinyl

private val GridMinCellSize = 180.dp

@Composable
fun SearchScreen(viewModel: SearchScreenViewModel = koinViewModel()) {
    val audioPlayerQueue: AudioPlayerQueue = koinInject()
    val shareService: ShareService = koinInject()
    val remotePlaybackController: RemotePlaybackController = koinInject()
    val searchResultsTitle = stringResource(Res.string.search_results_title)
    val downloadsViewModel: DownloadsViewModel = koinViewModel()
    val libraryRepository: LibraryRepository = koinInject()
    val blacklistRepository: BlacklistRepository = koinInject()
    val navigationCommands: NavigationCommands = koinInject()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val jamRoomService: JamRoomService = koinInject()
    val jamActive by jamRoomService.role.map { it != null }
        .collectAsStateWithLifecycle(initialValue = false)
    val isJamGuest by jamRoomService.role.map { it == JamRole.Guest }
        .collectAsStateWithLifecycle(initialValue = false)
    val selectedTab = state.selectedTab
    val scope = rememberCoroutineScope()
    val savedTrackIds by viewModel.savedTrackIds.collectAsStateWithLifecycle()
    var showAddToPlaylistPicker by remember { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var tracksToAddToPlaylist by remember { mutableStateOf<List<MetadataTrack>>(emptyList()) }
    val currentUserId by viewModel.currentUserId.collectAsStateWithLifecycle()

    val blacklistedTracks by blacklistRepository.blacklistedTracks.collectAsStateWithLifecycle(
        emptyList()
    )
    val blacklistedArtists by blacklistRepository.blacklistedArtists.collectAsStateWithLifecycle(
        emptyList()
    )

    val isExpanded =
        currentWindowWidthBreakpoint() isAtLeast WindowBreakpoints.Expanded && getPlatform().isDesktop()

    fun isTrackBlacklisted(track: MetadataTrack): Boolean {
        val trackIds = blacklistedTracks.map { it.id }.toSet()
        val artistIds = blacklistedArtists.map { it.id }.toSet()
        return track.id in trackIds || track.artists.any { it.id in artistIds }
    }

    fun toggleTrackBlacklist(track: MetadataTrack) {
        scope.launch {
            blacklistRepository.toggleTrack(track)
        }
    }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun openPodcastShow(show: PodcastShow) {
        navigationCommands.navigateTo(
            Routes.PodcastShow(
                feedUrl = show.feedUrl,
                title = show.title,
                artworkUrl = show.artworkUrl,
                author = show.author,
            )
        )
    }

    fun openDirectPodcastFeed(feedUrl: String) {
        navigationCommands.navigateTo(Routes.PodcastShow(feedUrl = feedUrl.trim()))
    }

    fun playSingleTrack(track: MetadataTrack) {
        if (isJamGuest) return
        remotePlaybackController.requestTrackPlay(track)
    }

    fun handleTrackOptionsAction(track: MetadataTrack, action: TrackOptionsAction) {
        scope.launch {
            when (action) {
                is TrackOptionsAction.StartRadio -> {}
                is TrackOptionsAction.PlayNext -> {
                    if (isJamGuest) return@launch
                    val queue = audioPlayerQueue.getQueue()
                    val existing = queue.find { entry ->
                        (entry as? QueueEntry.StreamingTrack)?.track?.id == track.id
                    }
                    if (existing != null) {
                        // Already in the local queue: move it to the next position
                        audioPlayerQueue.removeFromQueue(existing)
                        audioPlayerQueue.addAllAfterCurrent(
                            listOf(
                                QueueEntry.StreamingTrack(
                                    track = track,
                                    url = ""
                                )
                            )
                        )
                    } else {
                        remotePlaybackController.requestTrackPlayNext(track)
                    }
                }

                is TrackOptionsAction.AddToQueue -> {
                    remotePlaybackController.requestTrackAddToQueue(track)
                }

                is TrackOptionsAction.AddToJam -> {
                    remotePlaybackController.addTrackToJam(track)
                }

                is TrackOptionsAction.RemoveFromQueue -> {
                    if (isJamGuest) return@launch
                    val queue = audioPlayerQueue.getQueue()
                    queue.find { entry ->
                        (entry as? QueueEntry.StreamingTrack)?.track?.id == track.id
                    }?.let { audioPlayerQueue.removeFromQueue(it) }
                }

                is TrackOptionsAction.ToggleFavorite -> viewModel.toggleTrackIsFavorite(track.id)
                is TrackOptionsAction.Download -> downloadsViewModel.downloadTrack(track)
                is TrackOptionsAction.ToggleBlacklist -> toggleTrackBlacklist(track)
                is TrackOptionsAction.Share -> {
                    val uri = track.externalUri?.takeIf { it.isNotBlank() }
                    if (uri != null) {
                        shareService.share(uri, track.title)
                    }
                }

                is TrackOptionsAction.AddToPlaylist -> {
                    tracksToAddToPlaylist = listOf(track)
                    showAddToPlaylistPicker = true
                }
            }
        }
    }

    fun getTrackOptionsState(track: MetadataTrack): TrackOptionsState {
        val currentQueueEntry = audioPlayerQueue.currentQueueEntryFlow.value
        val currentTrackId = (currentQueueEntry as? QueueEntry.StreamingTrack)?.track?.id
        val queue = audioPlayerQueue.queueFlow.value
        val queueTrackIds = queue.mapNotNull { entry ->
            (entry as? QueueEntry.StreamingTrack)?.track?.id
        }.toSet()
        return TrackOptionsState(
            isInQueue = queueTrackIds.contains(track.id),
            isCurrentlyPlaying = track.id == currentTrackId,
            isFavorite = savedTrackIds.contains(track.id),
            isBlacklisted = isTrackBlacklisted(track)
        )
    }

    val queue by audioPlayerQueue.queueFlow.collectAsStateWithLifecycle(emptyList())
    val currentQueueEntry by audioPlayerQueue.currentQueueEntryFlow.collectAsStateWithLifecycle()

    fun getTrackOptionsStateReactive(track: MetadataTrack): TrackOptionsState {
        val currentTrackId = (currentQueueEntry as? QueueEntry.StreamingTrack)?.track?.id
        val queueTrackIds = queue.mapNotNull { entry ->
            (entry as? QueueEntry.StreamingTrack)?.track?.id
        }.toSet()
        return TrackOptionsState(
            isInQueue = queueTrackIds.contains(track.id),
            isCurrentlyPlaying = track.id == currentTrackId,
            isFavorite = savedTrackIds.contains(track.id),
            isBlacklisted = isTrackBlacklisted(track)
        )
    }

    fun bulkAddToQueue(tracks: List<MetadataTrack>) {
        remotePlaybackController.requestTracksAddToQueue(tracks, searchResultsTitle)
    }

    fun bulkAddToJam(tracks: List<MetadataTrack>) {
        remotePlaybackController.addTracksToJam(tracks)
    }

    fun bulkPlayNext(tracks: List<MetadataTrack>) {
        remotePlaybackController.requestTracksPlayNext(tracks, searchResultsTitle)
    }

    val searchPlaceholder = stringResource(
        if (state.hasMetadataPlugin) Res.string.search_placeholder_all
        else Res.string.podcasts_search_placeholder
    )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .appBackground()
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        if (!isExpanded) {
            SearchBar(
                query = state.query,
                placeholder = searchPlaceholder,
                onQueryChange = viewModel::onQueryChange,
                onClearQuery = viewModel::clearQuery,
                onSubmit = {
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    viewModel.submitSearch()
                },
            )
        } else {
            ApplicationMainBar(backButton = false)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isExpanded) {
                    SearchBar(
                        query = state.query,
                        placeholder = searchPlaceholder,
                        onQueryChange = viewModel::onQueryChange,
                        onClearQuery = viewModel::clearQuery,
                        onSubmit = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            viewModel.submitSearch()
                        },
                    )
                }

                SearchTabs(
                    tabs = state.tabs,
                    selectedTab = selectedTab,
                    onTabSelected = viewModel::onTabSelected
                )
            }

            if (state.query.isBlank() && state.recentSearches.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    val pluginError = state.metadataPluginError
                    if (!state.hasMetadataPlugin && !state.isLoadingSearchTypes) {
                        SearchMusicHintCard(
                            message = stringResource(Res.string.search_music_plugin_hint),
                            actionLabel = stringResource(Res.string.search_open_plugins),
                            onAction = { navigationCommands.navigateTo(Routes.Plugins) },
                        )
                    } else if (state.hasMetadataPlugin && pluginError != null) {
                        SearchMusicHintCard(
                            message = pluginError,
                            actionLabel = stringResource(Res.string.common_retry),
                            onAction = viewModel::retryCurrentSearch,
                        )
                    }
                    RecentSearchesSection(
                        recentSearches = state.recentSearches,
                        onSearchClick = { search ->
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            viewModel.applyRecentSearch(search)
                        },
                        onRemoveClick = viewModel::removeRecentSearch,
                        onClearAllClick = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            showClearHistoryDialog = true
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            } else {
                val searchTabStateHolder = rememberSaveableStateHolder()
                searchTabStateHolder.SaveableStateProvider(selectedTab) {
                when (selectedTab) {
                    SearchTab.ALL -> {
                        SearchAllTab(
                            query = state.query,
                            tracks = state.tracks,
                            albums = state.albums,
                            artists = state.artists,
                            playlists = state.playlists,
                            users = state.users,
                            podcasts = state.podcasts,
                            supportedSearchTypes = state.supportedSearchTypes,
                            onSeeAll = viewModel::onTabSelected,
                            onRetry = viewModel::retryCurrentSearch,
                            onTrackClick = ::playSingleTrack,
                            onTrackOptionsAction = ::handleTrackOptionsAction,
                            onTrackOptionsState = ::getTrackOptionsStateReactive,
                            onBulkDownload = { tracks -> downloadsViewModel.downloadTracks(tracks) },
                            onBulkAddToQueue = ::bulkAddToQueue,
                            onBulkPlayNext = ::bulkPlayNext,
                            onBulkAddToPlaylist = { tracks ->
                                tracksToAddToPlaylist = tracks
                                showAddToPlaylistPicker = true
                            },
                            onBulkAddToJam = ::bulkAddToJam,
                            isInJam = jamActive,
                            isJamGuest = isJamGuest,
                            onArtistClick = { artist ->
                                navigationCommands.navigateTo(Routes.Artist(artist.id))
                            },
                            onAlbumClick = { album ->
                                navigationCommands.navigateTo(Routes.Album(album.id))
                            },
                            onPodcastClick = ::openPodcastShow,
                            onArtistsOverflowClick = { track ->
                                // No-op for now, could show a dialog with all artists
                            },
                            modifier = Modifier
                                .fillMaxSize()
                        )
                    }

                    SearchTab.TRACK -> {
                        SearchTracksTab(
                            query = state.query,
                            tracks = state.tracks,
                            onRetry = viewModel::retryCurrentSearch,
                            onLoadNextPage = viewModel::loadNextTracks,
                            onTrackClick = ::playSingleTrack,
                            onTrackOptionsAction = ::handleTrackOptionsAction,
                            onTrackOptionsState = ::getTrackOptionsStateReactive,
                            onBulkDownload = { tracks -> downloadsViewModel.downloadTracks(tracks) },
                            onBulkAddToQueue = ::bulkAddToQueue,
                            onBulkPlayNext = ::bulkPlayNext,
                            onBulkAddToPlaylist = { tracks ->
                                tracksToAddToPlaylist = tracks
                                showAddToPlaylistPicker = true
                            },
                            onBulkAddToJam = ::bulkAddToJam,
                            isInJam = jamActive,
                            isJamGuest = isJamGuest,
                            onArtistClick = { artist ->
                                navigationCommands.navigateTo(Routes.Artist(artist.id))
                            },
                            onAlbumClick = { album ->
                                navigationCommands.navigateTo(Routes.Album(album.id))
                            },
                            onArtistsOverflowClick = { track ->
                                // No-op for now, could show a dialog with all artists
                            },
                            modifier = Modifier
                                .fillMaxSize()
                        )
                    }

                    SearchTab.PODCAST -> {
                        SearchPodcastsTab(
                            query = state.query,
                            podcasts = state.podcasts,
                            subscribedUrls = state.subscribedPodcastUrls,
                            hasMetadataPlugin = state.hasMetadataPlugin,
                            metadataPluginError = state.metadataPluginError,
                            isLoadingSearchTypes = state.isLoadingSearchTypes,
                            onRetry = viewModel::retryCurrentSearch,
                            onPodcastClick = ::openPodcastShow,
                            onOpenFeed = ::openDirectPodcastFeed,
                            onToggleSubscribe = viewModel::togglePodcastSubscription,
                            onOpenPlugins = { navigationCommands.navigateTo(Routes.Plugins) },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    SearchTab.PLAYLIST -> {
                        SearchPlaylistsTab(
                            query = state.query,
                            playlists = state.playlists,
                            onRetry = viewModel::retryCurrentSearch,
                            onLoadNextPage = viewModel::loadNextPlaylists,
                            modifier = Modifier
                                .fillMaxSize()
                        )
                    }

                    SearchTab.ALBUM -> {
                        SearchAlbumsTab(
                            query = state.query,
                            albums = state.albums,
                            onRetry = viewModel::retryCurrentSearch,
                            onLoadNextPage = viewModel::loadNextAlbums,
                            modifier = Modifier
                                .fillMaxSize()
                        )
                    }

                    SearchTab.ARTIST -> {
                        SearchArtistsTab(
                            query = state.query,
                            artists = state.artists,
                            onRetry = viewModel::retryCurrentSearch,
                            onLoadNextPage = viewModel::loadNextArtists,
                            modifier = Modifier
                                .fillMaxSize()
                        )
                    }

                    SearchTab.USER -> {
                        SearchUsersTab(
                            query = state.query,
                            users = state.users,
                            onRetry = viewModel::retryCurrentSearch,
                            onLoadNextPage = viewModel::loadNextUsers,
                            modifier = Modifier
                                .fillMaxSize()
                        )
                    }
                }
                }
            }
        }

        if (showClearHistoryDialog) {
            ClearSearchHistoryDialog(
                onConfirm = {
                    showClearHistoryDialog = false
                    viewModel.clearAllRecentSearches()
                },
                onDismiss = { showClearHistoryDialog = false },
            )
        }

        AddToPlaylistPicker(
            visible = showAddToPlaylistPicker,
            currentUserId = currentUserId,
            onDismiss = { showAddToPlaylistPicker = false },
            onPlaylistSelected = { playlistId ->
                scope.launch {
                    libraryRepository.addTracksToPlaylist(
                        playlistId,
                        tracksToAddToPlaylist.map { it.id }
                    )
                }
            })
    }
}

@Composable
private fun SearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSubmit: () -> Unit,
) {
    val searchState = rememberTextFieldState(query)
    var lastEmittedQuery by remember { mutableStateOf(query) }

    LaunchedEffect(searchState) {
        snapshotFlow { searchState.text.toString() }.collect { text ->
            lastEmittedQuery = text
            onQueryChange(text)
        }
    }
    LaunchedEffect(query) {
        // Only apply external/programmatic changes (clear, recent search); never echo back a
        // lagged keystroke from snapshotFlow and overwrite newer characters the user typed.
        if (query != lastEmittedQuery && searchState.text.toString() != query) {
            lastEmittedQuery = query
            searchState.edit { replace(0, length, query) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
    ) {
        MillenniumTextField(
            state = searchState,
            label = "",
            placeholder = placeholder,
            minimumHeight = 46.dp,
            contentPadding = PaddingValues(
                start = 42.dp,
                top = 10.dp,
                bottom = 10.dp,
                end = if (query.isNotEmpty()) 44.dp else 14.dp,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Enter || event.key == Key.NumPadEnter)
                    ) {
                        onSubmit()
                        true
                    } else {
                        false
                    }
                },
        )
        AppIcon(
            imageVector = Iconsax.IconsaxSearch,
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 14.dp)
                .size(18.dp),
            tint = AppTheme.colors.onSurfaceVariant,
        )
        if (query.isNotEmpty()) {
            MillenniumIconButton(
                icon = Iconsax.FluentDismiss,
                contentDescription = stringResource(Res.string.search_clear_query),
                onClick = onClearQuery,
                style = MillenniumIconButtonStyle.Quiet,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp),
            )
        }
    }
}

@Composable
private fun RecentSearchesSection(
    recentSearches: List<String>,
    onSearchClick: (String) -> Unit,
    onRemoveClick: (String) -> Unit,
    onClearAllClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bottomInset = LocalAppShellBottomInset.current
    val imeBottom = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
    val uniqueSearches = remember(recentSearches) {
        recentSearches.distinctBy { it.lowercase() }
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = maxOf(bottomInset, imeBottom) + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "recent_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(Res.string.search_recent_title),
                    style = AppTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = AppTheme.colors.onSurfaceVariant,
                )
                MillenniumButton(
                    onClick = onClearAllClick,
                    style = MillenniumButtonStyle.Quiet,
                    minSize = DpSize(0.dp, 32.dp),
                    padding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.search_clear_history_short),
                        style = AppTheme.typography.labelMedium,
                        color = AppTheme.colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        items(uniqueSearches, key = { "recent:${it.lowercase()}" }) { term ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(AppTheme.shapes.medium)
                    .clickable { onSearchClick(term) }
                    .padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppIcon(
                    imageVector = Iconsax.InconsaxClock,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppTheme.colors.onSurfaceVariant,
                )
                Text(
                    text = term,
                    style = AppTheme.typography.bodyLarge,
                    color = AppTheme.colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                MillenniumIconButton(
                    icon = Iconsax.FluentDismiss,
                    contentDescription = stringResource(Res.string.search_remove_recent),
                    onClick = { onRemoveClick(term) },
                    style = MillenniumIconButtonStyle.Quiet,
                )
            }
        }
    }
}

@Composable
private fun ClearSearchHistoryDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    MillenniumDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        MillenniumDialogHeader {
            MillenniumDialogTitle(text = stringResource(Res.string.search_clear_history_title))
            MillenniumDialogClose(contentDescription = stringResource(Res.string.common_close_dialog))
        }
        MillenniumDialogBody(scrollable = false) {
            Text(
                text = stringResource(Res.string.search_clear_history_message),
                style = AppTheme.typography.bodyMedium,
                color = AppTheme.colors.onSurfaceVariant,
            )
        }
        MillenniumDialogFooter {
            MillenniumButton(
                onClick = onDismiss,
                style = MillenniumButtonStyle.Secondary,
            ) {
                Text(stringResource(Res.string.common_cancel))
            }
            MillenniumButton(
                onClick = onConfirm,
                style = MillenniumButtonStyle.Danger,
            ) {
                Text(stringResource(Res.string.search_clear_history_confirm))
            }
        }
    }
}

@Composable
private fun SearchTabs(
    tabs: List<SearchTab>,
    selectedTab: SearchTab,
    onTabSelected: (SearchTab) -> Unit
) {
    val listState = rememberLazyListState()
    LazyRow(
        state = listState,
        modifier = Modifier.fillMaxWidth().dragScrollable(listState),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(tabs, key = { it.name }) { tab ->
            val isSelected = selectedTab == tab
            MillenniumButton(
                onClick = { onTabSelected(tab) },
                style = if (isSelected) {
                    MillenniumButtonStyle.Primary
                } else {
                    MillenniumButtonStyle.Secondary
                }
            ) {
                Text(tab.tabTitle())
            }
        }
    }
}

@Composable
private fun SearchAllTab(
    query: String,
    tracks: SearchPagedState<MetadataTrack>,
    albums: SearchPagedState<MetadataAlbum.Basic>,
    artists: SearchPagedState<MetadataArtist.Basic>,
    playlists: SearchPagedState<MetadataPlaylist>,
    users: SearchPagedState<MetadataUser>,
    podcasts: SearchPagedState<PodcastShow>,
    supportedSearchTypes: List<MetadataSupportedSearchType>,
    onSeeAll: (SearchTab) -> Unit,
    onRetry: () -> Unit,
    onTrackClick: (MetadataTrack) -> Unit,
    onTrackOptionsAction: (MetadataTrack, TrackOptionsAction) -> Unit,
    onTrackOptionsState: (MetadataTrack) -> TrackOptionsState,
    onBulkDownload: (List<MetadataTrack>) -> Unit,
    onBulkAddToQueue: (List<MetadataTrack>) -> Unit,
    onBulkPlayNext: (List<MetadataTrack>) -> Unit,
    onBulkAddToPlaylist: (List<MetadataTrack>) -> Unit,
    onBulkAddToJam: (List<MetadataTrack>) -> Unit,
    isInJam: Boolean,
    isJamGuest: Boolean,
    onArtistClick: (MetadataArtist.Basic) -> Unit,
    onAlbumClick: (MetadataAlbum.Detailed) -> Unit,
    onPodcastClick: (PodcastShow) -> Unit,
    onArtistsOverflowClick: (MetadataTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    if (query.isBlank()) {
        SearchMessage(message = stringResource(Res.string.search_start_typing), modifier = modifier)
        return
    }

    val hasAnyContent =
        tracks.items.isNotEmpty() || playlists.items.isNotEmpty() || albums.items.isNotEmpty() ||
            artists.items.isNotEmpty() || users.items.isNotEmpty() || podcasts.items.isNotEmpty()

    val hasAnyError = listOfNotNull(
        tracks.error,
        playlists.error,
        albums.error,
        artists.error,
        users.error,
        podcasts.error
    ).firstOrNull()
    val isLoadingAll =
        tracks.isLoading || playlists.isLoading || albums.isLoading || artists.isLoading ||
            users.isLoading || podcasts.isLoading

    if (!hasAnyContent && !isLoadingAll && hasAnyError != null) {
        ErrorDisplay(
            errorMessage = hasAnyError,
            onRetry = onRetry,
            modifier = modifier
        )
        return
    }

    if (!hasAnyContent && !isLoadingAll) {
        SearchMessage(message = stringResource(Res.string.search_no_results), modifier = modifier)
        return
    }

    val bottomInset = LocalAppShellBottomInset.current
    val showTracks =
        MetadataSupportedSearchType.TRACK in supportedSearchTypes && tracks.items.isNotEmpty()

    val secondarySections: @Composable () -> Unit = {
        Column(
            modifier = Modifier.padding(top = if (showTracks) 20.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (podcasts.items.isNotEmpty()) {
                SearchHorizontalSection(
                    title = stringResource(Res.string.search_section_podcasts),
                    onSeeAll = { onSeeAll(SearchTab.PODCAST) }) {
                    podcasts.items.distinctBy { it.feedUrl }.forEach { show ->
                        item(key = "pod:${show.feedUrl}") {
                            PodcastShowCard(
                                show = show,
                                onClick = { onPodcastClick(show) },
                            )
                        }
                    }
                }
            }

            if (MetadataSupportedSearchType.PLAYLIST in supportedSearchTypes && playlists.items.isNotEmpty()) {
                SearchHorizontalSection(
                    title = stringResource(Res.string.library_tab_playlists),
                    onSeeAll = { onSeeAll(SearchTab.PLAYLIST) }) {
                    playlists.items.distinctBy { it.id }.forEach { playlist ->
                        item(key = "pl:${playlist.id}") { PlaylistCard(playlist = playlist) }
                    }
                }
            }

            if (MetadataSupportedSearchType.ALBUM in supportedSearchTypes && albums.items.isNotEmpty()) {
                SearchHorizontalSection(
                    title = stringResource(Res.string.library_tab_albums),
                    onSeeAll = { onSeeAll(SearchTab.ALBUM) }) {
                    albums.items.distinctBy { it.id }.forEach { album ->
                        item(key = "alb:${album.id}") { AlbumCard(album = album) }
                    }
                }
            }

            if (MetadataSupportedSearchType.ARTIST in supportedSearchTypes && artists.items.isNotEmpty()) {
                SearchHorizontalSection(
                    title = stringResource(Res.string.library_tab_artists),
                    onSeeAll = { onSeeAll(SearchTab.ARTIST) }) {
                    artists.items.distinctBy { it.id }.forEach { artist ->
                        item(key = "art:${artist.id}") { ArtistCard(artist = artist) }
                    }
                }
            }

            if (MetadataSupportedSearchType.USER in supportedSearchTypes && users.items.isNotEmpty()) {
                SearchHorizontalSection(
                    title = stringResource(Res.string.search_section_users),
                    onSeeAll = { onSeeAll(SearchTab.USER) }) {
                    users.items.distinctBy { it.id }.forEach { user ->
                        item(key = "usr:${user.id}") { UserCard(user = user) }
                    }
                }
            }
        }
    }

    if (!showTracks) {
        // Avoid rendering TrackList's empty card container when only podcasts or collections matched.
        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp + bottomInset),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (MetadataSupportedSearchType.TRACK in supportedSearchTypes) {
                if (tracks.isLoading && tracks.items.isEmpty()) {
                    item(key = "tracks_loading") { SearchLoadingIndicator() }
                }
                if (tracks.error != null && tracks.items.isEmpty()) {
                    item(key = "tracks_error") { SearchMessageInline(tracks.error, isError = true) }
                }
            }
            item(key = "secondary_sections") { secondarySections() }
        }
        return
    }

    TrackList(
        tracks = tracks.items.take(20),
        isLoading = tracks.isLoading,
        error = tracks.error,
        hasMore = false,
        simplified = true,
        showEmptyMessage = false,
        modifier = modifier,
        onTrackClick = onTrackClick,
        onTrackOptionsAction = onTrackOptionsAction,
        trackOptionsState = onTrackOptionsState,
        onBulkDownload = onBulkDownload,
        onBulkAddToQueue = onBulkAddToQueue,
        onBulkPlayNext = onBulkPlayNext,
        onBulkAddToPlaylist = onBulkAddToPlaylist,
        onBulkAddToJam = onBulkAddToJam,
        isInJam = isInJam,
        isJamGuest = isJamGuest,
        onArtistClick = onArtistClick,
        onAlbumClick = onAlbumClick,
        onArtistsOverflowClick = onArtistsOverflowClick,
        contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp + bottomInset),
        headerContent = {
            Text(
                text = stringResource(Res.string.search_section_tracks),
                style = AppTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)
            )
        },
        footerContent = secondarySections
    )
}

@Composable
private fun SearchPodcastsTab(
    query: String,
    podcasts: SearchPagedState<PodcastShow>,
    subscribedUrls: Set<String>,
    hasMetadataPlugin: Boolean,
    metadataPluginError: String?,
    isLoadingSearchTypes: Boolean,
    onRetry: () -> Unit,
    onPodcastClick: (PodcastShow) -> Unit,
    onOpenFeed: (String) -> Unit,
    onToggleSubscribe: (PodcastShow) -> Unit,
    onOpenPlugins: () -> Unit,
    modifier: Modifier = Modifier
) {
    val trimmed = query.trim()
    val bottomInset = LocalAppShellBottomInset.current
    val isFeedUrl = isSafeHttpUrl(trimmed)

    Column(modifier = modifier) {
        if (!hasMetadataPlugin && !isLoadingSearchTypes) {
            SearchMusicHintCard(
                message = stringResource(Res.string.search_music_plugin_hint),
                actionLabel = stringResource(Res.string.search_open_plugins),
                onAction = onOpenPlugins,
            )
        } else if (hasMetadataPlugin && metadataPluginError != null) {
            SearchMusicHintCard(
                message = metadataPluginError,
                actionLabel = stringResource(Res.string.common_retry),
                onAction = onRetry,
            )
        }

        when {
            isFeedUrl -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    MillenniumCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AppIcon(
                                Iconsax.IconsaxHeadphone,
                                contentDescription = null,
                                tint = AppTheme.colors.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = trimmed,
                                style = AppTheme.typography.bodyMedium,
                                color = AppTheme.colors.onSurface,
                                maxLines = 2,
                                modifier = Modifier.weight(1f)
                            )
                            MillenniumButton(
                                onClick = { onOpenFeed(trimmed) },
                                minSize = DpSize(0.dp, 40.dp),
                                padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                style = MillenniumButtonStyle.Primary
                            ) {
                                Text(stringResource(Res.string.podcasts_open_feed), maxLines = 1)
                            }
                        }
                    }
                }
            }

            trimmed.isBlank() -> {
                SearchMessage(
                    message = stringResource(Res.string.search_start_typing_podcasts),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomInset)
                )
            }

            podcasts.isLoading && podcasts.items.isEmpty() -> {
                SearchLoadingIndicator(
                    message = stringResource(Res.string.search_loading_podcasts),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomInset)
                )
            }

            podcasts.error != null && podcasts.items.isEmpty() -> {
                ErrorDisplay(
                    errorMessage = podcasts.error,
                    onRetry = onRetry,
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomInset)
                )
            }

            podcasts.items.isEmpty() && !podcasts.isLoading -> {
                SearchMessage(
                    message = stringResource(Res.string.podcasts_no_results, trimmed),
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = bottomInset)
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = bottomInset + 16.dp
                    )
                ) {
                    items(podcasts.items.distinctBy { it.feedUrl }, key = { "pod:${it.feedUrl}" }) { show ->
                        PodcastResultRow(
                            show = show,
                            subscribed = show.feedUrl in subscribedUrls,
                            onClick = { onPodcastClick(show) },
                            onToggleSubscribe = { onToggleSubscribe(show) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchMusicHintCard(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    MillenniumCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        contentPadding = PaddingValues(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = message,
                style = AppTheme.typography.bodySmall,
                color = AppTheme.colors.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            MillenniumButton(
                onClick = onAction,
                style = MillenniumButtonStyle.Secondary,
                minSize = DpSize(0.dp, 36.dp),
                padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(actionLabel, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SearchTracksTab(
    query: String,
    tracks: SearchPagedState<MetadataTrack>,
    onRetry: () -> Unit,
    onLoadNextPage: () -> Unit,
    onTrackClick: (MetadataTrack) -> Unit,
    onTrackOptionsAction: (MetadataTrack, TrackOptionsAction) -> Unit,
    onTrackOptionsState: (MetadataTrack) -> TrackOptionsState,
    onBulkDownload: (List<MetadataTrack>) -> Unit,
    onBulkAddToQueue: (List<MetadataTrack>) -> Unit,
    onBulkPlayNext: (List<MetadataTrack>) -> Unit,
    onBulkAddToPlaylist: (List<MetadataTrack>) -> Unit,
    onBulkAddToJam: (List<MetadataTrack>) -> Unit,
    isInJam: Boolean,
    isJamGuest: Boolean,
    onArtistClick: (MetadataArtist.Basic) -> Unit,
    onAlbumClick: (MetadataAlbum.Detailed) -> Unit,
    onArtistsOverflowClick: (MetadataTrack) -> Unit,
    modifier: Modifier = Modifier
) {
    if (query.isBlank()) {
        SearchMessage(message = stringResource(Res.string.search_start_typing_tracks), modifier = modifier)
        return
    }

    if (tracks.isLoading && tracks.items.isEmpty()) {
        SearchLoadingIndicator(message = stringResource(Res.string.search_loading_tracks), modifier = modifier)
        return
    }

    if (tracks.error != null && tracks.items.isEmpty()) {
        ErrorDisplay(
            errorMessage = tracks.error,
            onRetry = onRetry,
            modifier = modifier
        )
        return
    }

    TrackList(
        tracks = tracks.items,
        error = tracks.error,
        hasMore = tracks.hasNextPage,
        isLoading = false,
        isLoadingNextPage = tracks.isLoading && tracks.items.isNotEmpty(),
        onLoadNextPage = onLoadNextPage,
        onTrackClick = onTrackClick,
        onTrackOptionsAction = onTrackOptionsAction,
        trackOptionsState = onTrackOptionsState,
        onBulkDownload = onBulkDownload,
        onBulkAddToQueue = onBulkAddToQueue,
        onBulkPlayNext = onBulkPlayNext,
        onBulkAddToPlaylist = onBulkAddToPlaylist,
        onBulkAddToJam = onBulkAddToJam,
        isInJam = isInJam,
        isJamGuest = isJamGuest,
        onArtistClick = onArtistClick,
        onAlbumClick = onAlbumClick,
        onArtistsOverflowClick = onArtistsOverflowClick,
        simplified = true,
        modifier = modifier
    )
}

@Composable
private fun SearchAlbumsTab(
    query: String,
    albums: SearchPagedState<MetadataAlbum.Basic>,
    onRetry: () -> Unit,
    onLoadNextPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    SearchGridTab(
        query = query,
        items = albums.items,
        isLoading = albums.isLoading,
        error = albums.error,
        hasNextPage = albums.hasNextPage,
        onRetry = onRetry,
        onLoadNextPage = onLoadNextPage,
        emptyMessage = stringResource(Res.string.search_no_albums),
        loadingMessage = stringResource(Res.string.search_loading_albums),
        modifier = modifier
    ) { album ->
        AlbumCard(album = album, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SearchArtistsTab(
    query: String,
    artists: SearchPagedState<MetadataArtist.Basic>,
    onRetry: () -> Unit,
    onLoadNextPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    SearchGridTab(
        query = query,
        items = artists.items,
        isLoading = artists.isLoading,
        error = artists.error,
        hasNextPage = artists.hasNextPage,
        onRetry = onRetry,
        onLoadNextPage = onLoadNextPage,
        emptyMessage = stringResource(Res.string.search_no_artists),
        loadingMessage = stringResource(Res.string.search_loading_artists),
        modifier = modifier
    ) { artist ->
        ArtistCard(artist = artist, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SearchPlaylistsTab(
    query: String,
    playlists: SearchPagedState<MetadataPlaylist>,
    onRetry: () -> Unit,
    onLoadNextPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    SearchGridTab(
        query = query,
        items = playlists.items,
        isLoading = playlists.isLoading,
        error = playlists.error,
        hasNextPage = playlists.hasNextPage,
        onRetry = onRetry,
        onLoadNextPage = onLoadNextPage,
        emptyMessage = stringResource(Res.string.search_no_playlists),
        loadingMessage = stringResource(Res.string.search_loading_playlists),
        modifier = modifier
    ) { playlist ->
        PlaylistCard(playlist = playlist, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun SearchUsersTab(
    query: String,
    users: SearchPagedState<MetadataUser>,
    onRetry: () -> Unit,
    onLoadNextPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    SearchGridTab(
        query = query,
        items = users.items,
        isLoading = users.isLoading,
        error = users.error,
        hasNextPage = users.hasNextPage,
        onRetry = onRetry,
        onLoadNextPage = onLoadNextPage,
        emptyMessage = stringResource(Res.string.search_no_users),
        loadingMessage = stringResource(Res.string.search_loading_users),
        modifier = modifier
    ) { user ->
        UserCard(user = user, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> SearchGridTab(
    query: String,
    items: List<T>,
    isLoading: Boolean,
    error: String?,
    hasNextPage: Boolean,
    onRetry: () -> Unit,
    onLoadNextPage: () -> Unit,
    emptyMessage: String,
    loadingMessage: String,
    modifier: Modifier = Modifier,
    itemContent: @Composable (T) -> Unit
) {
    if (query.isBlank()) {
        SearchMessage(message = stringResource(Res.string.search_start_typing), modifier = modifier)
        return
    }

    val gridState = rememberLazyGridState()
    val bottomInset = LocalAppShellBottomInset.current

    LaunchedEffect(gridState, items.size, hasNextPage, isLoading) {
        snapshotFlow { gridState.layoutInfo }
            .map { layoutInfo ->
                val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible to layoutInfo.totalItemsCount
            }
            .distinctUntilChanged()
            .collect { (lastVisible, totalItems) ->
                if (totalItems > 0 && lastVisible >= totalItems - 6 && hasNextPage && !isLoading) {
                    onLoadNextPage()
                }
            }
    }

    when {
        isLoading && items.isEmpty() -> {
            SearchLoadingIndicator(
                message = loadingMessage,
                modifier = modifier
            )
        }

        error != null && items.isEmpty() -> {
            ErrorDisplay(
                errorMessage = error,
                onRetry = onRetry,
                modifier = modifier
            )
        }

        !isLoading && items.isEmpty() -> {
            SearchMessage(message = emptyMessage, modifier = modifier)
        }

        else -> {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = GridMinCellSize),
                modifier = modifier.padding(horizontal = 12.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 16.dp + bottomInset),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(items) { item ->
                    itemContent(item)
                }

                if (isLoading && items.isNotEmpty()) {
                    items(4) {
                        SkeletonTree(true) {
                            PlayableCard(
                                title = "Sample Title",
                                subtitle = "Sample Subtitle",
                                imageURL = "https://placehold.co/600x400"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHorizontalSection(
    title: String,
    onSeeAll: () -> Unit,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = AppTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )

            Text(
                text = stringResource(Res.string.search_see_all),
                style = AppTheme.typography.labelLarge,
                color = AppTheme.colors.primary,
                modifier = Modifier.clickable(onClick = onSeeAll)
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun SearchTrackRow(
    index: Int,
    track: MetadataTrack,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = (index + 1).toString(),
            style = AppTheme.typography.labelMedium,
            color = AppTheme.colors.onSurfaceVariant,
            textAlign = TextAlign.End
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = track.title,
                style = AppTheme.typography.bodyLarge,
                maxLines = 1
            )
            Text(
                text = track.artists.joinToString { it.name },
                style = AppTheme.typography.bodySmall,
                color = AppTheme.colors.onSurfaceVariant,
                maxLines = 1
            )
        }

        if (track.album != null) Text(
            text = track.album!!.title,
            style = AppTheme.typography.bodyMedium,
            color = AppTheme.colors.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
    }
}

private val WarmSearchMessages: List<StringResource> = listOf(
    Res.string.search_warm_crates,
    Res.string.search_warm_cosmos,
    Res.string.search_warm_speakers,
    Res.string.search_warm_vinyl,
    Res.string.search_warm_music_gods,
    Res.string.search_warm_antennas,
    Res.string.search_warm_records
)

@Composable
private fun SearchLoadingIndicator(
    message: String? = null,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "search-loading")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "icon-rotation"
    )
    val bounce by infiniteTransition.animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "icon-bounce"
    )
    val messageIndex by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = WarmSearchMessages.size.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = WarmSearchMessages.size * 2000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "message-cycle"
    )
    val displayMessage =
        message ?: stringResource(WarmSearchMessages[messageIndex.toInt() % WarmSearchMessages.size])

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(64.dp),
            contentAlignment = Alignment.Center
        ) {
            AppIcon(
                imageVector = Iconsax.IconsaxSearchBroken,
                contentDescription = stringResource(Res.string.search_searching),
                tint = AppTheme.colors.primary,
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer {
                        rotationZ = rotation
                        translationY = bounce
                    })
        }
        MillenniumMarqueeProgress(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 16.dp)
        )
        AnimatedContent(
            targetState = displayMessage,
            transitionSpec = {
                fadeIn(tween(300)) togetherWith fadeOut(tween(300))
            },
            label = "message-transition"
        ) { msg ->
            Text(
                text = msg,
                color = AppTheme.colors.onSurfaceVariant,
                style = AppTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SearchMessage(
    message: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            color = if (isError) AppTheme.colors.error else AppTheme.colors.onSurfaceVariant,
            style = AppTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Composable
private fun SearchMessageInline(
    message: String,
    isError: Boolean = false
) {
    Text(
        text = message,
        color = if (isError) AppTheme.colors.error else AppTheme.colors.onSurfaceVariant,
        style = AppTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    )
}

@Composable
private fun SearchTab.tabTitle(): String = when (this) {
    SearchTab.ALL -> stringResource(Res.string.search_tab_all)
    SearchTab.TRACK -> stringResource(Res.string.search_section_tracks)
    SearchTab.PODCAST -> stringResource(Res.string.search_section_podcasts)
    SearchTab.PLAYLIST -> stringResource(Res.string.library_tab_playlists)
    SearchTab.ALBUM -> stringResource(Res.string.library_tab_albums)
    SearchTab.ARTIST -> stringResource(Res.string.library_tab_artists)
    SearchTab.USER -> stringResource(Res.string.search_section_users)
}
