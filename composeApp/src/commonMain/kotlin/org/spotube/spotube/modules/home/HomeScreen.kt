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

package org.spotube.spotube.modules.home


import org.spotube.spotube.core.ui.theming.engine.AppComponents
import org.spotube.spotube.core.ui.theming.engine.AppSlots
import org.spotube.spotube.core.ui.theming.engine.AppState
import org.spotube.spotube.core.ui.theming.engine.ScreensSlots
import org.spotube.spotube.core.ui.theming.appBackground
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.theme.MillenniumTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.remote.PlaybackDestinationAction
import org.spotube.spotube.core.remote.RemoteCollectionType
import org.spotube.spotube.core.remote.RemotePlaybackController
import org.spotube.spotube.resources.iconsax.IconsaxMusic
import org.spotube.spotube.resources.iconsax.IconsaxPlay

import org.spotube.spotube.core.ui.theming.AppTheme
import com.composeunstyled.Text
import org.spotube.millennium.composables.MillenniumPullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.currentWindowWidthBreakpoint
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.spotube.PlatformType
import org.spotube.spotube.core.ui.component.AlbumCard
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.spotube.core.ui.component.ArtistCard
import org.spotube.spotube.core.ui.component.ErrorDisplay
import org.spotube.spotube.core.ui.component.KiwiWordmark
import org.spotube.spotube.core.ui.component.PlaylistCard
import org.spotube.spotube.core.ui.component.ThemeToggleButton
import org.spotube.spotube.core.ui.theming.isLightAppearance
import org.spotube.spotube.modules.settings.SettingsRepository
import org.spotube.spotube.modules.settings.Theme
import org.spotube.spotube.core.ui.component.TrackCard
import org.spotube.spotube.core.ui.component.UserCard
import org.spotube.spotube.core.ui.component.FeaturedCarousel
import org.spotube.spotube.core.ui.component.VerticalScrollbar
import org.spotube.spotube.core.ui.component.cards.PlayableCard
import org.spotube.spotube.core.ui.component.dragScrollable
import org.spotube.spotube.core.ui.misc.SkeletonTree
import org.spotube.spotube.core.ui.misc.cleanDisplayText
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.modules.podcast.PodcastShow
import org.spotube.spotube.modules.podcast.PodcastShowCard
import org.spotube.spotube.modules.shell.ConnectStatusBanner
import org.spotube.spotube.modules.update.AppUpdateBanner
import org.spotube.spotube.modules.update.AppUpdateDialog
import org.spotube.spotube.modules.update.AppUpdateService
import org.spotube.spotube.AppBuildInfo
import org.spotube.spotube.openUrlInBrowser
import org.spotube.spotube.resources.iconsax.IconsaxSoundTwotone
import org.spotube.spotube.getPlatform
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.spotube.spotube.modules.shell.LocalAppSnackbarHostState
import org.spotube.spotube.modules.support.LocalSupportPrompt
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxHeart2
import org.spotube.spotube.resources.iconsax.IconsaxMirroringScreen
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import spotube.composeapp.generated.resources.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.spotube.millennium.adaptive.WindowBreakpoints
import org.spotube.spotube.resources.iconsax.IconsaxMirrorScreenRegular

private const val SHOW_HEADER_SUPPORT_HEART = false

@Composable
fun HomeScreen(viewModel: HomeScreenViewModel) {
    val navigationCommands = koinInject<NavigationCommands>()
    val settingsRepository = koinInject<SettingsRepository>()
    val appUpdateService = koinInject<AppUpdateService>()
    val availableAppUpdate by appUpdateService.availableUpdate.collectAsStateWithLifecycle()
    var showUpdateDialog by remember { mutableStateOf(false) }
    val openSupport = LocalSupportPrompt.current
    val snackbarHostState = LocalAppSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val openDownloadPage: () -> Unit = {
        runCatching { openUrlInBrowser(AppBuildInfo.DOWNLOAD_PAGE_URL) }
            .onFailure {
                scope.launch {
                    snackbarHostState?.showSnackbar("Couldn't open browser. Visit ${AppBuildInfo.DOWNLOAD_PAGE_URL}")
                }
            }
    }
    val isDark = !isLightAppearance()
    // AppSidebar (which holds the Jam/Devices tabs) only appears at Expanded+; show the
    // top-bar actions whenever the sidebar is absent so Medium-width screens don't lose them (#3273).
    val isSmallScreen = currentWindowWidthBreakpoint() isBelow WindowBreakpoints.Expanded
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val podcastsState by viewModel.podcastsState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    val selectedGenreId = when (val s = state) {
        is HomeScreenState.Data -> s.selectedGenreId
        else -> null
    }

    // Only reset scroll when the user switches genres; do not clobber restored scroll on back navigation.
    var lastGenreId by rememberSaveable { mutableStateOf(selectedGenreId) }
    LaunchedEffect(selectedGenreId) {
        if (selectedGenreId != lastGenreId) {
            lastGenreId = selectedGenreId
            listState.scrollToItem(0)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo }
            .map { layoutInfo ->
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
                val totalItems = layoutInfo.totalItemsCount
                Pair(lastVisibleIndex, totalItems)
            }
            .distinctUntilChanged()
            .collect { (lastVisibleIndex, totalItems) ->
                if (
                    lastVisibleIndex != null &&
                    totalItems > 0 &&
                    lastVisibleIndex >= totalItems - 2
                ) {
                    viewModel.loadMoreData()
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .appBackground()
    ) {
        val toggleTheme: () -> Unit = {
            val nextTheme = if (isDark) Theme.LIGHT else Theme.DARK
            scope.launch {
                val current = settingsRepository.getCurrentSettings()
                settingsRepository.updateSettings(current.copy(theme = nextTheme))
            }
        }
        ApplicationMainBar(
            backButton = false,
            title = {
                if (isSmallScreen) {
                    KiwiWordmark()
                } else {
                    Text(stringResource(Res.string.home_title_browse))
                }
            },
            centerOverlay = {
                ThemeToggleButton(
                    isDark = isDark,
                    onToggle = toggleTheme
                )
            },
            actions = {
                if (isSmallScreen) {
                    MillenniumIconButton(
                        onClick = { navigationCommands.navigateTo(Routes.Devices) },
                        style = MillenniumIconButtonStyle.Secondary
                    ) {
                        AppIcon(
                            imageVector = Iconsax.IconsaxMirrorScreenRegular,
                            contentDescription = stringResource(Res.string.devices_title)
                        )
                    }
                    MillenniumIconButton(
                        onClick = { navigationCommands.navigateTo(Routes.Jam) },
                        style = MillenniumIconButtonStyle.Secondary
                    ) {
                        AppIcon(
                            imageVector = Iconsax.IconsaxSoundTwotone,
                            contentDescription = stringResource(Res.string.jam_screen_title)
                        )
                    }
                    if (SHOW_HEADER_SUPPORT_HEART) {
                        val supportLabel = stringResource(Res.string.support_button_label)
                        MillenniumIconButton(
                            onClick = openSupport,
                            style = MillenniumIconButtonStyle.Secondary
                        ) {
                            AppIcon(
                                imageVector = Iconsax.IconsaxHeart2,
                                contentDescription = supportLabel
                            )
                        }
                    }
                }
            })
        if (isSmallScreen) {
            ConnectStatusBanner(
                onOpenRemote = { navigationCommands.navigateTo(Routes.RemoteControl) },
                onOpenJam = { navigationCommands.navigateTo(Routes.Jam) }
            )
        }
        AppUpdateBanner(
            update = availableAppUpdate,
            onOpenDetails = { showUpdateDialog = true },
            onUpdate = openDownloadPage,
            onDismiss = {
                showUpdateDialog = false
                appUpdateService.dismissUpdate()
            }
        )
        if (showUpdateDialog) {
            availableAppUpdate?.let { update ->
                AppUpdateDialog(
                    update = update,
                    onDismiss = { showUpdateDialog = false },
                    onIgnore = {
                        showUpdateDialog = false
                        appUpdateService.ignoreUpdate()
                    },
                    onUpdate = {
                        showUpdateDialog = false
                        openDownloadPage()
                    }
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f)
        ) {
            if (!isSmallScreen) {
                HomeContent(
                    listState = listState,
                    state = state,
                    podcastsState = podcastsState,
                    onRetry = { viewModel.refresh() },
                    onRetryPodcasts = { viewModel.retryPodcasts() },
                    onGenreSelected = { viewModel.selectGenre(it) })
            } else {
                MillenniumPullToRefreshBox(
                    isRefreshing = state is HomeScreenState.Loading,
                    onRefresh = {
                        viewModel.refresh()
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                    HomeContent(
                        listState = listState,
                        state = state,
                        podcastsState = podcastsState,
                        onRetry = { viewModel.refresh() },
                        onRetryPodcasts = { viewModel.retryPodcasts() },
                        onGenreSelected = { viewModel.selectGenre(it) })
                }
            }

            VerticalScrollbar(
                listState = listState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
            )
        }
    }
}

@Composable
private fun HomeContent(
    listState: androidx.compose.foundation.lazy.LazyListState,
    state: HomeScreenState,
    podcastsState: HomePodcastsState,
    onRetry: () -> Unit,
    onRetryPodcasts: () -> Unit,
    onGenreSelected: (String) -> Unit
) {
    val shellBottomInset = LocalAppShellBottomInset.current
    val navigationCommands = koinInject<NavigationCommands>()
    val openPodcastShow: (PodcastShow) -> Unit = { show ->
        navigationCommands.navigateTo(
            Routes.PodcastShow(
                feedUrl = show.feedUrl,
                title = show.title,
                artworkUrl = show.artworkUrl,
                author = show.author,
            )
        )
    }
    val screen = AppComponents.slot(ScreensSlots.ScreenRoot)[AppState.Default]
    val contentPadding = remember(shellBottomInset, screen) {
        PaddingValues(top = screen.topPadding, bottom = screen.bottomPadding + shellBottomInset)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(screen.sectionSpacing)
    ) {
        when (state) {
            is HomeScreenState.Loading -> {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        repeat(3) {
                            SkeletonTree(true) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(180.dp)
                                            .padding(horizontal = 16.dp)
                                    )
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(horizontal = 16.dp)
                                    ) {
                                        items(4) {
                                            PlayableCard(
                                                title = "Item Title",
                                                subtitle = "Subtitle",
                                                imageURL = "https://placehold.co/600x400"
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is HomeScreenState.Error -> {
                item {
                    ErrorDisplay(
                        errorMessage = state.message,
                        onRetry = onRetry
                    )
                }
            }

            is HomeScreenState.Data -> {
                if (state.featuredItems.isNotEmpty()) {
                    item {
                        FeaturedCarousel(items = state.featuredItems)
                    }
                }

                if (state.genres.isNotEmpty()) {
                    item {
                        GenreTabs(
                            genres = state.genres,
                            selectedGenreId = state.selectedGenreId,
                            onGenreSelected = onGenreSelected
                        )
                    }
                }

                val selectedGenreIndex = state.genres.indexOfFirst { it.id == state.selectedGenreId }
                val selectedGenre = state.genres.getOrNull(selectedGenreIndex)
                val isPodcastTab = selectedGenre != null && isPodcastGenre(selectedGenre)
                val isAllTab = selectedGenre != null && !isPodcastTab && isAllHomeGenre(selectedGenre, selectedGenreIndex)
                val currentSections = state.selectedGenreId?.let { state.browseSections[it] }
                    ?.let(::filterNonEmptySections)

                if (isPodcastTab) {
                    if (podcastsState.subscribed.isNotEmpty()) {
                        item(key = "home_podcasts_subscribed") {
                            HomePodcastSectionRow(
                                title = "Your podcasts",
                                shows = podcastsState.subscribed,
                                spotlightStyle = true,
                                onShowClick = openPodcastShow,
                            )
                        }
                    }
                    if (podcastsState.isLoadingCategories && podcastsState.categorySections.isEmpty()) {
                        item(key = "home_podcasts_skeleton") {
                            SkeletonTree(true) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    repeat(2) {
                                        LazyRow(
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            contentPadding = PaddingValues(horizontal = 16.dp)
                                        ) {
                                            items(4) {
                                                PlayableCard(
                                                    title = "Podcast Show",
                                                    subtitle = "Host",
                                                    imageURL = "https://placehold.co/300x300"
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (podcastsState.hasError && podcastsState.categorySections.isEmpty() && podcastsState.subscribed.isEmpty()) {
                        item(key = "home_podcasts_error") {
                            ErrorDisplay(
                                errorMessage = stringResource(Res.string.podcasts_search_error),
                                onRetry = onRetryPodcasts,
                            )
                        }
                    } else {
                        itemsIndexed(
                            items = podcastsState.categorySections,
                            key = { _, section -> "home_podcast_cat_${section.id}" }
                        ) { index, section ->
                            HomePodcastSectionRow(
                                title = section.title,
                                subtitle = section.subtitle,
                                shows = section.shows,
                                spotlightStyle = index == 0 && podcastsState.subscribed.isEmpty(),
                                onShowClick = openPodcastShow,
                            )
                        }
                    }
                } else if (currentSections == null) {
                    item {
                        SkeletonTree(true) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp)
                                ) {
                                    items(4) {
                                        PlayableCard(
                                            title = "Item Title",
                                            subtitle = "Subtitle",
                                            imageURL = "https://placehold.co/600x400"
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val podcastInsertAfter = if (isAllTab && (podcastsState.subscribed.isNotEmpty() || podcastsState.topShows.isNotEmpty())) {
                        minOf(2, currentSections.size)
                    } else {
                        -1
                    }
                    val firstHalf = if (podcastInsertAfter >= 0) currentSections.take(podcastInsertAfter) else currentSections
                    val secondHalf = if (podcastInsertAfter >= 0) currentSections.drop(podcastInsertAfter) else emptyList()

                    itemsIndexed(firstHalf) { index, section ->
                        HomeSection(
                            title = section.title,
                            subtitle = section.description,
                            items = section.items,
                            spotlightStyle = index == 0
                        )
                    }
                    if (podcastInsertAfter >= 0) {
                        if (podcastsState.subscribed.isNotEmpty()) {
                            item(key = "home_all_podcasts_subscribed") {
                                HomePodcastSectionRow(
                                    title = "Your podcasts",
                                    shows = podcastsState.subscribed,
                                    onShowClick = openPodcastShow,
                                )
                            }
                        }
                        if (podcastsState.topShows.isNotEmpty()) {
                            item(key = "home_all_podcasts_top") {
                                HomePodcastSectionRow(
                                    title = "Popular podcasts",
                                    shows = podcastsState.topShows,
                                    onShowClick = openPodcastShow,
                                )
                            }
                        }
                    }
                    itemsIndexed(secondHalf) { index, section ->
                        HomeSection(
                            title = section.title,
                            subtitle = section.description,
                            items = section.items,
                            spotlightStyle = false
                        )
                    }
                }

                if (!isPodcastTab && state is HomeScreenState.Data.LoadingMore) {
                    item {
                        SkeletonTree(true) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp)
                                        .padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    contentPadding = PaddingValues(horizontal = 16.dp)
                                ) {
                                    items(4) {
                                        PlayableCard(
                                            title = "Item Title",
                                            subtitle = "Subtitle",
                                            imageURL = "https://placehold.co/600x400"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    }
}

@Composable
private fun HomePodcastSectionRow(
    title: String,
    shows: List<PodcastShow>,
    onShowClick: (PodcastShow) -> Unit,
    subtitle: String? = null,
    spotlightStyle: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (shows.isEmpty()) return
    val rowState = rememberLazyListState()
    val header = AppComponents.slot(ScreensSlots.SectionHeader)[AppState.Default]

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(header.spacing)
    ) {
        val cleanedSubtitle = subtitle?.let(::cleanDisplayText)?.takeIf { it.isNotEmpty() }
        if (cleanedSubtitle != null) Text(
            text = cleanedSubtitle.uppercase(),
            style = header.subtitleStyle.copy(
                color = AppTheme.colors.primary,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.06.em
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = header.horizontalPadding)
        )
        Text(
            text = title,
            style = header.titleStyle.copy(
                fontWeight = FontWeight.Bold,
                color = if (spotlightStyle) AppTheme.colors.primary else AppTheme.colors.onSurface
            ),
            modifier = Modifier.padding(horizontal = header.horizontalPadding).offset(y = header.titleOffset)
        )

        LazyRow(
            state = rowState,
            modifier = Modifier.dragScrollable(rowState),
            contentPadding = PaddingValues(horizontal = header.horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(header.itemSpacing),
            verticalAlignment = Alignment.Top
        ) {
            items(shows, key = { it.feedUrl }) { show ->
                PodcastShowCard(
                    show = show,
                    onClick = { onShowClick(show) },
                )
            }
        }
    }
}

@Composable
private fun HomeSection(
    title: String,
    subtitle: String? = null,
    items: List<MetadataBrowseItem>,
    spotlightStyle: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val rowState = rememberLazyListState()
    val header = AppComponents.slot(ScreensSlots.SectionHeader)[AppState.Default]

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(header.spacing)
    ) {
        val cleanedSubtitle = subtitle?.let(::cleanDisplayText)?.takeIf { it.isNotEmpty() }
        if (cleanedSubtitle != null) Text(
            text = cleanedSubtitle.uppercase(),
            style = header.subtitleStyle.copy(
                color = AppTheme.colors.primary,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.06.em
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = header.horizontalPadding)
        )
        Text(
            text = title,
            style = header.titleStyle.copy(
                fontWeight = FontWeight.Bold,
                color = if (spotlightStyle) AppTheme.colors.primary else AppTheme.colors.onSurface
            ),
            modifier = Modifier.padding(horizontal = header.horizontalPadding).offset(y = header.titleOffset)
        )

        LazyRow(
            state = rowState,
            modifier = Modifier.dragScrollable(rowState),
            contentPadding = PaddingValues(horizontal = header.horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(header.itemSpacing),
            verticalAlignment = Alignment.Top
        ) {
            items(items) { browseItem ->
                if (spotlightStyle && browseItem !is MetadataBrowseItem.Artist && browseItem !is MetadataBrowseItem.User) {
                    HomeCircularSpotlightCard(item = browseItem)
                } else {
                    when (browseItem) {
                        is MetadataBrowseItem.Album -> AlbumCard(album = browseItem.data)
                        is MetadataBrowseItem.Artist -> ArtistCard(artist = browseItem.data)
                        is MetadataBrowseItem.Playlist -> PlaylistCard(playlist = browseItem.data)
                        is MetadataBrowseItem.Track -> TrackCard(track = browseItem.data)
                        is MetadataBrowseItem.User -> UserCard(user = browseItem.data)
                    }
                }
            }
        }
    }
}

/** Circular-artwork spotlight card inspired by the "BLAST TODAY" reference section. */
@Composable
private fun HomeCircularSpotlightCard(
    item: MetadataBrowseItem,
    navigationCommands: NavigationCommands = koinInject(),
    remotePlaybackController: RemotePlaybackController = koinInject(),
    audioPlayerQueue: AudioPlayerQueue = koinInject()
) {
    val scope = rememberCoroutineScope()
    val cardShape = RoundedCornerShape(24.dp)
    val imageUrl = when (item) {
        is MetadataBrowseItem.Album -> item.data.thumbnails.firstOrNull()?.url
        is MetadataBrowseItem.Playlist -> item.data.thumbnails.firstOrNull()?.url
        is MetadataBrowseItem.Track -> (item.data.album?.thumbnails ?: item.data.thumbnails)?.firstOrNull()?.url
        else -> null
    }
    val category = when (item) {
        is MetadataBrowseItem.Album -> stringResource(Res.string.media_album)
        is MetadataBrowseItem.Playlist -> stringResource(Res.string.media_playlist)
        is MetadataBrowseItem.Track -> stringResource(Res.string.media_track)
        else -> stringResource(Res.string.media_browser_featured)
    }.uppercase()
    val title = cleanDisplayText(
        when (item) {
            is MetadataBrowseItem.Album -> item.data.title
            is MetadataBrowseItem.Playlist -> item.data.title
            is MetadataBrowseItem.Track -> item.data.title
            else -> ""
        }
    )
    val subtitle = cleanDisplayText(
        when (item) {
            is MetadataBrowseItem.Album -> item.data.artists.joinToString { it.name }
            is MetadataBrowseItem.Playlist -> item.data.owner?.displayName ?: item.data.owner?.username.orEmpty()
            is MetadataBrowseItem.Track -> item.data.artists.joinToString { it.name }
            else -> ""
        }
    )
    val openItem: () -> Unit = {
        when (item) {
            is MetadataBrowseItem.Album -> navigationCommands.navigateTo(Routes.Album(item.data.id))
            is MetadataBrowseItem.Playlist -> navigationCommands.navigateTo(Routes.Playlist(item.data.id))
            is MetadataBrowseItem.Track -> scope.launch {
                audioPlayerQueue.load(
                    entries = listOf(QueueEntry.StreamingTrack(track = item.data, url = "")),
                    autoPlay = true,
                    startPosition = 0,
                    collectionEntry = null
                )
            }
            else -> {}
        }
    }
    val playItem: () -> Unit = {
        when (item) {
            is MetadataBrowseItem.Album -> remotePlaybackController.requestCollectionPlay(
                RemoteCollectionType.Album, item.data.id, item.data.title
            )
            is MetadataBrowseItem.Playlist -> remotePlaybackController.requestCollectionPlay(
                RemoteCollectionType.Playlist, item.data.id, item.data.title
            )
            else -> openItem()
        }
    }

    Column(
        modifier = Modifier
            .width(164.dp)
            .clip(cardShape)
            .background(AppTheme.colors.surfaceVariant)
            .border(1.dp, AppTheme.colors.outline.copy(alpha = 0.55f), cardShape)
            .clickable(onClick = openItem)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier.size(104.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .shadow(6.dp, CircleShape)
                    .clip(CircleShape)
                    .background(AppTheme.colors.surface)
                    .border(2.dp, AppTheme.colors.surface, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (!imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    AppIcon(
                        imageVector = Iconsax.IconsaxMusic,
                        contentDescription = null,
                        tint = AppTheme.colors.onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .clickable(onClick = playItem)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                AppIcon(
                    imageVector = Iconsax.IconsaxPlay,
                    contentDescription = stringResource(Res.string.player_play_content_description),
                    tint = Color.White,
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = stringResource(Res.string.player_play_content_description),
                    style = AppTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = category,
                style = AppTheme.typography.labelSmall.copy(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.08.em
                ),
                color = AppTheme.colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = title,
                style = AppTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = AppTheme.colors.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = AppTheme.typography.bodySmall.copy(fontSize = 11.sp),
                    color = AppTheme.colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GenreTabs(
    genres: List<MetadataBrowseGenre>,
    selectedGenreId: String?,
    onGenreSelected: (String) -> Unit
) {
    val rowState = rememberLazyListState()

    LazyRow(
        state = rowState,
        modifier = Modifier.dragScrollable(rowState),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(genres) { genre ->
            MillenniumButton(
                onClick = { onGenreSelected(genre.id) },
                style = if (selectedGenreId == genre.id) {
                    MillenniumButtonStyle.Primary
                } else {
                    MillenniumButtonStyle.Secondary
                }
            ) {
                Text(genre.name)
            }
        }
    }
}
