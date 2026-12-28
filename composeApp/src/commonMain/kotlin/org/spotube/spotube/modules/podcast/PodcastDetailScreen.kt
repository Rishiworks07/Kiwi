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

package org.spotube.spotube.modules.podcast

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumCard
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumSpokeSpinner
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.spotube.core.ui.component.cards.MediaArtwork
import org.spotube.spotube.core.ui.component.cards.MediaEmptyState
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.core.ui.theming.appBackground
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxAdd
import org.spotube.spotube.resources.iconsax.IconsaxAddSquare
import org.spotube.spotube.resources.iconsax.IconsaxCheckCircle
import org.spotube.spotube.resources.iconsax.IconsaxHeadphone
import org.spotube.spotube.resources.iconsax.IconsaxPlayCircle2
import org.spotube.spotube.resources.iconsax.IconsaxRefreshRight
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.podcasts_add_to_queue
import spotube.composeapp.generated.resources.podcasts_episodes_title
import spotube.composeapp.generated.resources.podcasts_load_error
import spotube.composeapp.generated.resources.podcasts_no_episodes
import spotube.composeapp.generated.resources.podcasts_play_episode
import spotube.composeapp.generated.resources.podcasts_retry
import spotube.composeapp.generated.resources.podcasts_subscribe
import spotube.composeapp.generated.resources.podcasts_subscribed

@Composable
fun PodcastDetailScreen(
    viewModel: PodcastDetailViewModel,
    @Suppress("UNUSED_PARAMETER") navigationCommands: NavigationCommands,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val bottomInset = LocalAppShellBottomInset.current
    var descriptionExpanded by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().appBackground()) {
        ApplicationMainBar(
            backButton = true,
            title = {
                Text(
                    state.show.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            actions = {
                MillenniumIconButton(
                    icon = Iconsax.IconsaxRefreshRight,
                    contentDescription = "Refresh",
                    loading = state.isLoading,
                    onClick = viewModel::loadFeed,
                    style = MillenniumIconButtonStyle.Quiet,
                )
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().widthIn(max = 960.dp),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 12.dp,
                    bottom = bottomInset + 20.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "podcast_header") {
                    MillenniumCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(16.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MediaArtwork(
                                    model = state.show.artworkUrl.ifBlank { null },
                                    title = state.show.title,
                                    modifier = Modifier.size(104.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    placeholderIcon = Iconsax.IconsaxHeadphone,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        state.show.title,
                                        style = AppTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = AppTheme.colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (state.show.author.isNotBlank()) {
                                        Text(
                                            state.show.author,
                                            style = AppTheme.typography.bodyMedium,
                                            color = AppTheme.colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (state.show.category.isNotBlank()) {
                                        Text(
                                            state.show.category,
                                            style = AppTheme.typography.labelMedium,
                                            color = AppTheme.colors.primary,
                                            maxLines = 1,
                                        )
                                    }
                                    MillenniumButton(
                                        onClick = viewModel::toggleSubscription,
                                        minSize = DpSize(0.dp, 36.dp),
                                        padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        style = if (state.isSubscribed) {
                                            MillenniumButtonStyle.Secondary
                                        } else {
                                            MillenniumButtonStyle.Primary
                                        },
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            AppIcon(
                                                if (state.isSubscribed) Iconsax.IconsaxCheckCircle
                                                else Iconsax.IconsaxAdd,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                stringResource(
                                                    if (state.isSubscribed) Res.string.podcasts_subscribed
                                                    else Res.string.podcasts_subscribe
                                                ),
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                            if (state.show.description.isNotBlank()) {
                                Text(
                                    state.show.description,
                                    style = AppTheme.typography.bodyMedium,
                                    color = AppTheme.colors.onSurfaceVariant,
                                    maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable {
                                        descriptionExpanded = !descriptionExpanded
                                    },
                                )
                            }
                        }
                    }
                }

                when {
                    state.isLoading && state.episodes.isEmpty() -> {
                        item(key = "podcast_loading") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                MillenniumSpokeSpinner(size = 28.dp)
                            }
                        }
                    }
                    state.loadFailed && state.episodes.isEmpty() -> {
                        item(key = "podcast_error") {
                            MediaEmptyState(
                                icon = Iconsax.IconsaxHeadphone,
                                title = stringResource(Res.string.podcasts_load_error),
                                action = {
                                    MillenniumButton(
                                        onClick = viewModel::loadFeed,
                                        style = MillenniumButtonStyle.Primary,
                                    ) {
                                        Text(stringResource(Res.string.podcasts_retry))
                                    }
                                },
                            )
                        }
                    }
                    !state.isLoading && state.episodes.isEmpty() -> {
                        item(key = "podcast_empty_episodes") {
                            MediaEmptyState(
                                icon = Iconsax.IconsaxHeadphone,
                                title = stringResource(Res.string.podcasts_no_episodes),
                            )
                        }
                    }
                    state.episodes.isNotEmpty() -> {
                        item(key = "podcast_episodes_heading") {
                            Text(
                                stringResource(Res.string.podcasts_episodes_title),
                                style = AppTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = AppTheme.colors.onSurface,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(state.episodes, key = { it.id }) { episode ->
                            PodcastEpisodeRow(
                                episode = episode,
                                onPlay = { viewModel.playEpisode(episode) },
                                onAddToQueue = { viewModel.addEpisodeToQueue(episode) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PodcastEpisodeRow(
    episode: PodcastEpisode,
    onPlay: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    var justQueued by remember(episode.id) { mutableStateOf(false) }
    LaunchedEffect(justQueued) {
        if (justQueued) {
            delay(1_500L)
            justQueued = false
        }
    }

    val durationText = remember(episode.durationMs) { formatPodcastDuration(episode.durationMs) }
    val metaLine = listOf(episode.publishedAt, durationText)
        .filter { it.isNotBlank() }
        .joinToString(" • ")

    MillenniumCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onPlay)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    episode.title,
                    style = AppTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = AppTheme.colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (metaLine.isNotBlank()) {
                    Text(
                        metaLine,
                        style = AppTheme.typography.labelSmall,
                        color = AppTheme.colors.primary,
                        maxLines = 1,
                    )
                }
                if (episode.description.isNotBlank()) {
                    Text(
                        episode.description,
                        style = AppTheme.typography.bodySmall,
                        color = AppTheme.colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                MillenniumIconButton(
                    icon = if (justQueued) Iconsax.IconsaxCheckCircle else Iconsax.IconsaxAddSquare,
                    contentDescription = stringResource(Res.string.podcasts_add_to_queue),
                    onClick = {
                        onAddToQueue()
                        justQueued = true
                    },
                    style = MillenniumIconButtonStyle.Quiet,
                )
                MillenniumIconButton(
                    icon = Iconsax.IconsaxPlayCircle2,
                    contentDescription = stringResource(Res.string.podcasts_play_episode),
                    onClick = onPlay,
                    style = MillenniumIconButtonStyle.Primary,
                )
            }
        }
    }
}
