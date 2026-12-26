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

package org.spotube.spotube.core.ui.component


import org.spotube.spotube.core.ui.theming.engine.AppComponents
import org.spotube.spotube.core.ui.theming.engine.AppState
import org.spotube.spotube.core.ui.theming.engine.ContentSlots
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

import org.spotube.spotube.core.ui.theming.AppTheme
import com.composeunstyled.Text
import com.composeunstyled.currentWindowWidthBreakpoint
import org.spotube.millennium.adaptive.WindowBreakpoints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueCollectionEntry
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes
import org.spotube.spotube.core.remote.CollectionPlaybackKey
import org.spotube.spotube.core.remote.PlaybackDestinationAction
import org.spotube.spotube.core.remote.RemoteCollectionType
import org.spotube.spotube.core.remote.RemotePlaybackController
import org.spotube.spotube.core.ui.coverflow.Coverflow
import org.spotube.spotube.core.ui.coverflow.CoverflowParams
import org.spotube.spotube.core.ui.coverflow.rememberCoverflowState
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxMusic
import org.spotube.spotube.resources.iconsax.IconsaxPause
import org.spotube.spotube.resources.iconsax.IconsaxPlay
import org.spotube.spotube.resources.iconsax.IconsaxPlayCircle
import org.spotube.spotube.resources.iconsax.Play
import org.spotube.spotube.core.ui.misc.cleanDisplayText
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.*

@Composable
fun FeaturedCarousel(
    items: List<MetadataBrowseItem>,
    modifier: Modifier = Modifier) {
    val filteredItems = remember(items) {
        items.filter { it is MetadataBrowseItem.Album || it is MetadataBrowseItem.Playlist || it is MetadataBrowseItem.Track }
    }

    if (filteredItems.isEmpty()) return

    FeaturedCarouselContent(
        items = filteredItems)
}

@Composable
private fun FeaturedCarouselContent(
    items: List<MetadataBrowseItem>,
    modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    val isSmallScreen = currentWindowWidthBreakpoint() isBelow WindowBreakpoints.Medium
    val cardWidth = if (isSmallScreen) 276.dp else 320.dp

    LazyRow(
        state = listState,
        modifier = modifier
            .fillMaxWidth()
            .dragScrollable(listState),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        items(
            items = items,
            key = { it.hashCode() }
        ) { item ->
            FeaturedCarouselCard(
                item = item,
                isCentered = true,
                modifier = Modifier.width(cardWidth)
            )
        }
    }
}

@Composable
private fun FeaturedCarouselCard(
    item: MetadataBrowseItem,
    isCentered: Boolean,
    modifier: Modifier = Modifier,
    onScrollToCenter: () -> Unit = { }) {
    val navigationCommands = koinInject<NavigationCommands>()
    val audioPlayerQueue = koinInject<AudioPlayerQueue>()

    val hazeState = rememberHazeState()
    val look = AppComponents.slot(ContentSlots.FeaturedCarousel)[AppState.Default]
    val bannerShape = RoundedCornerShape(22.dp)

    val thumbnailUrl = when (item) {
        is MetadataBrowseItem.Album -> item.data.thumbnails.firstOrNull()?.url
        is MetadataBrowseItem.Playlist -> item.data.thumbnails.firstOrNull()?.url
        is MetadataBrowseItem.Track -> (item.data.album?.thumbnails ?: item.data.thumbnails)?.firstOrNull()?.url
        else -> null
    }

    val categoryLabel = when (item) {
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
            is MetadataBrowseItem.Playlist -> item.data.owner?.displayName ?: item.data.owner?.username
            ?: stringResource(Res.string.media_playlist)

            is MetadataBrowseItem.Track -> item.data.artists.joinToString { it.name }
            else -> ""
        }
    )

    val buttonBlurStyle = remember(look.buttonBlur, look.buttonGlassTint) {
        HazeBlurStyle {
            blurRadius(look.buttonBlur)
            colorEffects(listOf(HazeColorEffect.tint(look.buttonGlassTint)))
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = categoryLabel,
                style = AppTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.08.em
                ),
                color = AppTheme.colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = title,
                style = AppTheme.typography.titleMedium.copy(
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = AppTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = AppTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = AppTheme.colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .shadow(
                    elevation = 4.dp,
                    shape = bannerShape,
                    ambientColor = Color.Black.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.14f)
                )
                .clip(bannerShape)
                .border(1.dp, AppTheme.colors.outline.copy(alpha = 0.6f), bannerShape)
                .clickable {
                    if (!isCentered) {
                        onScrollToCenter()
                        return@clickable
                    }
                    when (item) {
                        is MetadataBrowseItem.Album -> navigationCommands.navigateTo(Routes.Album(item.data.id))
                        is MetadataBrowseItem.Playlist -> navigationCommands.navigateTo(Routes.Playlist(item.data.id))
                        is MetadataBrowseItem.Track -> {}
                        else -> {}
                    }
                }
                .hazeSource(hazeState)
        ) {
            if (!thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AppTheme.colors.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    AppIcon(
                        imageVector = Iconsax.IconsaxMusic,
                        contentDescription = null,
                        tint = AppTheme.colors.onSurfaceVariant,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.30f),
                                Color.Black.copy(alpha = 0.18f),
                                Color.Black.copy(alpha = 0.72f)
                            )
                        )
                    )
            )

            Text(
                text = title,
                style = AppTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = subtitle,
                    style = AppTheme.typography.bodySmall.copy(fontSize = 12.sp),
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )

                FeaturedPlayButton(
                    item = item,
                    audioPlayerQueue = audioPlayerQueue,
                    navigationCommands = navigationCommands,
                    enabled = isCentered,
                    modifier = Modifier
                        .clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .hazeBlur(
                            input = HazeInput.Sources(hazeState),
                            style = buttonBlurStyle,
                        )
                )
            }
        }
    }
}

@Composable
private fun FeaturedPlayButton(
    item: MetadataBrowseItem,
    audioPlayerQueue: AudioPlayerQueue,
    navigationCommands: NavigationCommands,
    remotePlaybackController: RemotePlaybackController = koinInject(),
    enabled: Boolean,
    modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val currentCollectionEntry by audioPlayerQueue.currentCollectionEntryFlow.collectAsStateWithLifecycle()
    val busyCollections by remotePlaybackController.busyCollections.collectAsStateWithLifecycle()
    val look = AppComponents.slot(ContentSlots.FeaturedCarousel)[AppState.Default]

    when (item) {
        is MetadataBrowseItem.Album -> {
            val isPlaying = currentCollectionEntry is QueueCollectionEntry.Album &&
                    (currentCollectionEntry as QueueCollectionEntry.Album).id == item.data.id

            Box(
                modifier = modifier.size(look.buttonSize),
                contentAlignment = Alignment.BottomEnd
            ) {
                MillenniumIconButton(
                    style = MillenniumIconButtonStyle.Quiet,
                    onClick = {
                        if (isPlaying) {
                            navigationCommands.navigateTo(Routes.Album(item.data.id))
                        } else {
                            remotePlaybackController.requestCollectionPlay(
                                RemoteCollectionType.Album,
                                item.data.id,
                                item.data.title
                            )
                        }
                    },
                    enabled = enabled,
                    loading = CollectionPlaybackKey(
                        RemoteCollectionType.Album, item.data.id, PlaybackDestinationAction.Play
                    ) in busyCollections,
                    foreground = look.buttonTint
                ) {
                    AppIcon(
                        imageVector = if (isPlaying) Iconsax.IconsaxPause else Iconsax.IconsaxPlay,
                        contentDescription = null,
                        tint = look.buttonTint
                    )
                }
            }
        }

        is MetadataBrowseItem.Playlist -> {
            val isPlaying = currentCollectionEntry is QueueCollectionEntry.Playlist &&
                    (currentCollectionEntry as QueueCollectionEntry.Playlist).id == item.data.id

            Box(
                modifier = modifier.size(look.buttonSize),
                contentAlignment = Alignment.BottomEnd
            ) {
                MillenniumIconButton(
                    style = MillenniumIconButtonStyle.Quiet,
                    onClick = {
                        if (isPlaying) {
                            navigationCommands.navigateTo(Routes.Playlist(item.data.id))
                        } else {
                            remotePlaybackController.requestCollectionPlay(
                                RemoteCollectionType.Playlist,
                                item.data.id,
                                item.data.title
                            )
                        }
                    },
                    enabled = enabled,
                    loading = CollectionPlaybackKey(
                        RemoteCollectionType.Playlist, item.data.id, PlaybackDestinationAction.Play
                    ) in busyCollections,
                    foreground = look.buttonTint
                ) {
                    AppIcon(
                        imageVector = if (isPlaying) Iconsax.IconsaxPause else Iconsax.IconsaxPlay,
                        contentDescription = null,
                        tint = look.buttonTint
                    )
                }
            }
        }

        is MetadataBrowseItem.Track -> {
            val queueEntry = QueueEntry.StreamingTrack(track = item.data, url = "")
            val currentTrack by audioPlayerQueue.currentQueueEntryFlow.collectAsStateWithLifecycle()
            val isPlaying =
                currentTrack is QueueEntry.StreamingTrack && (currentTrack as QueueEntry.StreamingTrack).track.id ==
                        item.data.id

            Box(
                modifier = modifier.size(look.buttonSize),
                contentAlignment = Alignment.BottomEnd
            ) {
                MillenniumIconButton(
                    style = MillenniumIconButtonStyle.Quiet,
                    onClick = {
                        scope.launch {
                            audioPlayerQueue.load(
                                entries = listOf(queueEntry),
                                autoPlay = true,
                                startPosition = 0,
                                collectionEntry = null)
                        }
                    },
                    enabled = enabled
                ) {
                    AppIcon(
                        imageVector = if (isPlaying) Iconsax.IconsaxPause else Iconsax.IconsaxPlay,
                        contentDescription = null,
                        tint = look.buttonTint
                    )
                }
            }
        }

        else -> {}
    }
}
