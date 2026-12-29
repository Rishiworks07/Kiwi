/* Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.spotube.spotube.modules.downloads

import org.spotube.spotube.core.ui.theming.appPanelBrush
import org.spotube.millennium.composables.MillenniumStripedProgress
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composeunstyled.Text
import org.spotube.spotube.core.ui.component.cards.MediaArtwork
import org.spotube.spotube.core.ui.component.cards.MediaEmptyState
import org.spotube.spotube.core.ui.component.ApplicationMainBar
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.modules.shell.LocalAppShellBottomInset
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxDirectboxReceive
import org.spotube.spotube.resources.iconsax.IconsaxCloseSquare
import org.spotube.spotube.resources.iconsax.IconsaxPlay
import org.spotube.spotube.resources.iconsax.IconsaxRefreshRight
import org.spotube.spotube.resources.iconsax.IconsaxShuffle
import org.spotube.spotube.resources.iconsax.IconsaxTrash
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumDialog
import org.spotube.millennium.composables.MillenniumDialogBody
import org.spotube.millennium.composables.MillenniumDialogClose
import org.spotube.millennium.composables.MillenniumDialogFooter
import org.spotube.millennium.composables.MillenniumDialogHeader
import org.spotube.millennium.composables.MillenniumDialogTitle
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.theme.MillenniumTheme
import org.spotube.millennium.theme.millenniumSurface
import spotube.composeapp.generated.resources.*

@Composable
fun DownloadsScreen(
    modifier: Modifier = Modifier,
    viewModel: DownloadsViewModel = koinViewModel(),
    headerInAppBar: Boolean = false,
    topContent: @Composable () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<DownloadRowUiState?>(null) }
    Column(modifier.fillMaxSize()) {
        if (headerInAppBar) {
            ApplicationMainBar(
                backButton = false,
                title = { DownloadsToolbarTitle() },
                subtitle = { DownloadsToolbarSummary(state) },
                actions = { DownloadsToolbarActions(state, viewModel::clearFailed) }
            )
            topContent()
        }
        DownloadsContent(
            state = state,
            onCancel = viewModel::cancel,
            onRetry = viewModel::retry,
            onRemove = { id ->
                val target = state.items.firstOrNull { it.id == id }
                if (target?.status == DownloadStatus.Completed) {
                    pendingDelete = target
                } else {
                    viewModel.remove(id)
                }
            },
            onClearFailed = viewModel::clearFailed,
            modifier = Modifier.weight(1f)
                .then(if (headerInAppBar) Modifier.padding(horizontal = 12.dp) else Modifier),
            showHeader = !headerInAppBar,
            onPlay = viewModel::playTrack,
            onPlayAll = { viewModel.playAll(shuffle = false) },
            onShuffleAll = { viewModel.playAll(shuffle = true) },
        )
    }
    pendingDelete?.let { target ->
        DeleteDownloadDialog(
            title = target.title,
            onConfirm = {
                pendingDelete = null
                viewModel.remove(target.id)
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun DeleteDownloadDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    MillenniumDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        MillenniumDialogHeader {
            MillenniumDialogTitle(text = stringResource(Res.string.downloads_delete_title))
            MillenniumDialogClose(contentDescription = stringResource(Res.string.common_close_dialog))
        }
        MillenniumDialogBody(scrollable = false) {
            Text(
                text = stringResource(Res.string.downloads_delete_message, title),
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
                Text(stringResource(Res.string.downloads_delete_confirm))
            }
        }
    }
}

@Composable
internal fun DownloadsToolbarTitle() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AppIcon(
            Iconsax.IconsaxDirectboxReceive,
            null,
            tint = AppTheme.colors.primary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            stringResource(Res.string.library_tab_downloads),
            style = AppTheme.typography.titleMedium
        )
    }
}

@Composable
internal fun DownloadsToolbarSummary(state: DownloadsUiState) {
    Column(Modifier.padding(start = 28.dp)) {
        when {
            state.activeCount > 0 -> Text(
                stringResource(Res.string.downloads_summary, state.activeCount, state.completedCount),
                style = AppTheme.typography.bodySmall, color = AppTheme.colors.onSurfaceVariant
            )
            state.completedCount == 1 -> Text(
                stringResource(Res.string.downloads_summary_offline_one),
                style = AppTheme.typography.bodySmall, color = AppTheme.colors.onSurfaceVariant
            )
            state.completedCount > 1 -> Text(
                stringResource(Res.string.downloads_summary_offline_many, state.completedCount),
                style = AppTheme.typography.bodySmall, color = AppTheme.colors.onSurfaceVariant
            )
        }
        // Only show the folder path while empty so the offline library header stays clean.
        if (state.items.isEmpty() && state.folder.isNotBlank()) Text(
            stringResource(Res.string.downloads_saved_to, state.folder),
            style = AppTheme.typography.bodySmall, color = MillenniumTheme.colors.muted,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun DownloadsToolbarActions(state: DownloadsUiState, onClearFailed: () -> Unit) {
    if (state.canClearFailed) MillenniumButton(
        onClick = onClearFailed,
        style = MillenniumButtonStyle.Secondary
    ) {
        Text(
            stringResource(Res.string.downloads_clear_failed),
            style = AppTheme.typography.labelMedium
        )
    }
}

@Composable
internal fun DownloadsContent(
    state: DownloadsUiState,
    onCancel: (String) -> Unit,
    onRetry: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearFailed: () -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    onPlay: (String) -> Unit = {},
    onPlayAll: () -> Unit = {},
    onShuffleAll: () -> Unit = {},
) {
    val inset = LocalAppShellBottomInset.current
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 960.dp).fillMaxSize()) {
            if (showHeader) Row(
                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    DownloadsToolbarTitle()
                    DownloadsToolbarSummary(state)
                }
                DownloadsToolbarActions(state, onClearFailed)
            }
            if (state.playableCount > 0) Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp, top = if (showHeader) 0.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MillenniumButton(
                    onClick = onPlayAll,
                    style = MillenniumButtonStyle.Primary,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppIcon(Iconsax.IconsaxPlay, null, modifier = Modifier.size(16.dp))
                        Text(stringResource(Res.string.downloads_play_all), maxLines = 1)
                    }
                }
                MillenniumButton(
                    onClick = onShuffleAll,
                    style = MillenniumButtonStyle.Secondary,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppIcon(Iconsax.IconsaxShuffle, null, modifier = Modifier.size(16.dp))
                        Text(stringResource(Res.string.downloads_shuffle), maxLines = 1)
                    }
                }
            }
            if (state.items.isEmpty()) MediaEmptyState(
                icon = Iconsax.IconsaxDirectboxReceive,
                title = stringResource(Res.string.downloads_empty),
                description = stringResource(Res.string.downloads_empty_subtitle),
                modifier = Modifier.padding(bottom = inset)
            )
            else LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    top = if (showHeader || state.playableCount > 0) 0.dp else 16.dp,
                    bottom = inset + 16.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.items, key = { it.id }) { row ->
                    DownloadListRow(
                        item = row,
                        onCancel = { onCancel(row.id) },
                        onRetry = { onRetry(row.id) },
                        onRemove = { onRemove(row.id) },
                        onPlay = if (row.isPlayable) ({ onPlay(row.id) }) else null,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DownloadListRow(
    item: DownloadRowUiState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onPlay: (() -> Unit)? = null,
) {
    val colors = MillenniumTheme.colors
    val rowShape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth()
            .millenniumSurface(
                background = appPanelBrush(),
                shape = rowShape,
                borderColor = colors.border,
                borderWidth = 1.dp,
                innerGlowColor = colors.highlight.copy(alpha = 0.2f)
            )
            .clip(rowShape)
            .then(if (onPlay != null) Modifier.clickable(onClick = onPlay) else Modifier)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MediaArtwork(item.coverBytes ?: item.artworkUrl, item.title, Modifier.size(52.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                item.title,
                style = AppTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                item.artists,
                style = AppTheme.typography.bodySmall,
                color = AppTheme.colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                when (item.status) {
                    DownloadStatus.Downloading -> stringResource(
                        Res.string.downloads_status_downloading,
                        item.percent
                    )

                    DownloadStatus.Queued -> stringResource(Res.string.downloads_status_queued)
                    DownloadStatus.Completed -> stringResource(
                        if (item.isPlayable) Res.string.downloads_status_offline
                        else Res.string.downloads_status_completed
                    )
                    DownloadStatus.Cancelled -> stringResource(Res.string.downloads_status_cancelled)
                    is DownloadStatus.Failed -> if (item.error != null) stringResource(
                        Res.string.downloads_status_failed_error,
                        item.error
                    ) else stringResource(Res.string.downloads_status_failed)
                },
                style = AppTheme.typography.labelSmall,
                color = when (item.status) {
                    is DownloadStatus.Failed -> AppTheme.colors.error
                    DownloadStatus.Completed -> AppTheme.colors.primary
                    else -> AppTheme.colors.onSurfaceVariant
                },
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (item.status == DownloadStatus.Downloading) MillenniumStripedProgress(
                progress = item.progress,
                modifier = Modifier.fillMaxWidth(),
                height = 6.dp
            )
        }
        if (onPlay != null) {
            MillenniumIconButton(
                onClick = onPlay,
                modifier = Modifier.size(40.dp),
                style = MillenniumIconButtonStyle.Primary
            ) {
                AppIcon(
                    Iconsax.IconsaxPlay,
                    stringResource(Res.string.downloads_action_play)
                )
            }
        }
        MillenniumIconButton(
            onClick = when (item.action) {
                DownloadRowAction.Cancel -> onCancel; DownloadRowAction.Retry -> onRetry; DownloadRowAction.Remove -> onRemove
            },
            modifier = Modifier.size(40.dp), style = MillenniumIconButtonStyle.Secondary
        ) {
            AppIcon(
                when (item.action) {
                    DownloadRowAction.Cancel -> Iconsax.IconsaxCloseSquare; DownloadRowAction.Retry -> Iconsax.IconsaxRefreshRight; DownloadRowAction.Remove -> Iconsax.IconsaxTrash
                },
                stringResource(
                    when (item.action) {
                        DownloadRowAction.Cancel -> Res.string.downloads_action_cancel; DownloadRowAction.Retry -> Res.string.downloads_action_retry; DownloadRowAction.Remove -> Res.string.downloads_action_remove
                    }
                )
            )
        }
    }
}
