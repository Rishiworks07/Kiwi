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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumCard
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumTextField
import org.spotube.spotube.core.ui.component.cards.MediaArtwork
import org.spotube.spotube.core.ui.component.cards.MediaEmptyState
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxAdd
import org.spotube.spotube.resources.iconsax.IconsaxCheckCircle
import org.spotube.spotube.resources.iconsax.IconsaxCloseSquare
import org.spotube.spotube.resources.iconsax.IconsaxHeadphone
import org.spotube.spotube.resources.iconsax.IconsaxSearchBroken
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.common_retry
import spotube.composeapp.generated.resources.podcasts_empty_subtitle
import spotube.composeapp.generated.resources.podcasts_empty_title
import spotube.composeapp.generated.resources.podcasts_no_results
import spotube.composeapp.generated.resources.podcasts_open_feed
import spotube.composeapp.generated.resources.podcasts_results_title
import spotube.composeapp.generated.resources.podcasts_search_action
import spotube.composeapp.generated.resources.podcasts_search_error
import spotube.composeapp.generated.resources.podcasts_search_placeholder
import spotube.composeapp.generated.resources.podcasts_subscribe
import spotube.composeapp.generated.resources.podcasts_subscribed
import spotube.composeapp.generated.resources.podcasts_subscriptions_title

@Composable
fun PodcastsScreen(
    viewModel: PodcastsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val bottomInset = LocalAppShellBottomInset.current
    val subscribedUrls = state.subscribedUrls
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    Column(
        modifier = Modifier.fillMaxSize().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MillenniumTextField(
                state = viewModel.searchFieldState,
                label = "",
                placeholder = stringResource(Res.string.podcasts_search_placeholder),
                minimumHeight = 40.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            (event.key == Key.Enter || event.key == Key.NumPadEnter)
                        ) {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            viewModel.submit()
                            true
                        } else {
                            false
                        }
                    },
            )
            if (state.query.isNotEmpty()) {
                MillenniumIconButton(
                    icon = Iconsax.IconsaxCloseSquare,
                    contentDescription = "Clear search",
                    onClick = viewModel::clearSearch,
                    style = MillenniumIconButtonStyle.Quiet,
                )
            }
            MillenniumButton(
                onClick = {
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    viewModel.submit()
                },
                loading = state.isSearching,
                minSize = DpSize(0.dp, 40.dp),
                padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                style = MillenniumButtonStyle.Primary,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!state.isDirectFeedUrl) {
                        AppIcon(
                            Iconsax.IconsaxSearchBroken,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        stringResource(
                            if (state.isDirectFeedUrl) Res.string.podcasts_open_feed
                            else Res.string.podcasts_search_action
                        ),
                        maxLines = 1,
                    )
                }
            }
        }

        val showEmptyLanding = state.subscriptions.isEmpty() &&
            state.results.isEmpty() &&
            state.lastSearchedQuery.isEmpty() &&
            !state.isSearching &&
            !state.hasError

        if (showEmptyLanding) {
            MediaEmptyState(
                icon = Iconsax.IconsaxHeadphone,
                title = stringResource(Res.string.podcasts_empty_title),
                description = stringResource(Res.string.podcasts_empty_subtitle),
                modifier = Modifier.weight(1f).padding(bottom = bottomInset),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(
                    start = 4.dp,
                    end = 4.dp,
                    top = 4.dp,
                    bottom = bottomInset + 16.dp,
                ),
            ) {
                if (state.subscriptions.isNotEmpty()) {
                    item(key = "podcasts_subscriptions_header") {
                        Text(
                            stringResource(Res.string.podcasts_subscriptions_title),
                            style = AppTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = AppTheme.colors.onSurface,
                        )
                    }
                    item(key = "podcasts_subscriptions_row") {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) {
                            items(state.subscriptions.distinctBy { it.feedUrl }, key = { "sub:${it.feedUrl}" }) { show ->
                                PodcastShowCard(
                                    show = show,
                                    onClick = { viewModel.openShow(show) },
                                )
                            }
                        }
                    }
                }

                if (state.hasError) {
                    item(key = "podcasts_error") {
                        MillenniumCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    stringResource(Res.string.podcasts_search_error),
                                    modifier = Modifier.weight(1f),
                                    style = AppTheme.typography.bodyMedium,
                                    color = AppTheme.colors.onSurfaceVariant,
                                )
                                MillenniumButton(
                                    onClick = viewModel::submit,
                                    style = MillenniumButtonStyle.Secondary,
                                    minSize = DpSize(0.dp, 36.dp),
                                    padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(stringResource(Res.string.common_retry))
                                }
                            }
                        }
                    }
                } else if (state.results.isNotEmpty()) {
                    item(key = "podcasts_results_header") {
                        Text(
                            stringResource(Res.string.podcasts_results_title),
                            style = AppTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = AppTheme.colors.onSurface,
                            modifier = Modifier.padding(top = if (state.subscriptions.isNotEmpty()) 6.dp else 0.dp),
                        )
                    }
                    items(state.results.distinctBy { it.feedUrl }, key = { "res:${it.feedUrl}" }) { show ->
                        PodcastResultRow(
                            show = show,
                            subscribed = show.feedUrl in subscribedUrls,
                            onClick = { viewModel.openShow(show) },
                            onToggleSubscribe = { viewModel.toggleSubscription(show) },
                        )
                    }
                } else if (state.lastSearchedQuery.isNotEmpty() && !state.isSearching) {
                    item(key = "podcasts_no_results") {
                        Text(
                            stringResource(Res.string.podcasts_no_results, state.lastSearchedQuery),
                            style = AppTheme.typography.bodyMedium,
                            color = AppTheme.colors.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PodcastShowCard(
    show: PodcastShow,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(124.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MediaArtwork(
            model = show.artworkUrl.ifBlank { null },
            title = show.title,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = RoundedCornerShape(12.dp),
            placeholderIcon = Iconsax.IconsaxHeadphone,
        )
        Text(
            show.title,
            style = AppTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = AppTheme.colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (show.author.isNotBlank()) {
            Text(
                show.author,
                style = AppTheme.typography.bodySmall,
                color = AppTheme.colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PodcastResultRow(
    show: PodcastShow,
    subscribed: Boolean,
    onClick: () -> Unit,
    onToggleSubscribe: () -> Unit,
) {
    MillenniumCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MediaArtwork(
                model = show.artworkUrl.ifBlank { null },
                title = show.title,
                modifier = Modifier.size(64.dp),
                shape = RoundedCornerShape(12.dp),
                placeholderIcon = Iconsax.IconsaxHeadphone,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    show.title,
                    style = AppTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = AppTheme.colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (show.author.isNotBlank()) {
                    Text(
                        show.author,
                        style = AppTheme.typography.bodySmall,
                        color = AppTheme.colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (show.category.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        show.category,
                        style = AppTheme.typography.labelSmall,
                        color = AppTheme.colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            MillenniumButton(
                onClick = onToggleSubscribe,
                minSize = DpSize(0.dp, 40.dp),
                padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                style = if (subscribed) MillenniumButtonStyle.Secondary else MillenniumButtonStyle.Primary,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AppIcon(
                        if (subscribed) Iconsax.IconsaxCheckCircle else Iconsax.IconsaxAdd,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        stringResource(
                            if (subscribed) Res.string.podcasts_subscribed
                            else Res.string.podcasts_subscribe
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
