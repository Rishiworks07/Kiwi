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

package org.spotube.spotube.modules.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DownloadRowAction { Cancel, Retry, Remove }

data class DownloadRowUiState(
    val id: String,
    val title: String,
    val artists: String,
    val artworkUrl: String?,
    val status: DownloadStatus,
    val progress: Float,
    val percent: Int,
    val error: String?,
    val action: DownloadRowAction,
    val savedLocation: String? = null,
    val isPlayable: Boolean = false,
    val coverBytes: ByteArray? = null
)

data class DownloadsUiState(
    val items: List<DownloadRowUiState> = emptyList(),
    val activeCount: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val playableCount: Int = 0,
    val canClearFailed: Boolean = false,
    /** Folder new downloads are saved to, shown in the empty state so users know where files go. */
    val folder: String = ""
)

internal fun downloadsUiState(
    items: List<DownloadItem>,
    folder: String = "",
    coverBytesFor: (String) -> ByteArray? = { null },
): DownloadsUiState {
    val sorted = items.sortedWith(DownloadItemComparator)
    val completedCount = sorted.count { it.status == DownloadStatus.Completed }
    val failedCount = sorted.count { it.status is DownloadStatus.Failed || it.status == DownloadStatus.Cancelled }
    val playableCount = sorted.count {
        it.status == DownloadStatus.Completed && !it.savedLocation.isNullOrBlank()
    }
    return DownloadsUiState(
        items = sorted.map { item ->
            val progress = item.progress.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
            val playable = item.status == DownloadStatus.Completed && !item.savedLocation.isNullOrBlank()
            DownloadRowUiState(
                id = item.id,
                title = item.title,
                artists = item.artists,
                artworkUrl = item.artworkUrl ?: (item.track?.album?.thumbnails
                    ?: item.track?.thumbnails)?.firstOrNull()?.url?.takeIf { it.isNotBlank() },
                status = item.status,
                progress = progress,
                percent = (progress * 100).toInt(),
                error = item.errorMessage ?: (item.status as? DownloadStatus.Failed)?.error,
                action = when (item.status) {
                    DownloadStatus.Completed -> DownloadRowAction.Remove
                    is DownloadStatus.Failed, DownloadStatus.Cancelled -> DownloadRowAction.Retry
                    else -> DownloadRowAction.Cancel
                },
                savedLocation = item.savedLocation,
                isPlayable = playable,
                coverBytes = item.savedLocation?.let(coverBytesFor)
            )
        },
        activeCount = items.count { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued },
        completedCount = completedCount,
        failedCount = failedCount,
        playableCount = playableCount,
        canClearFailed = failedCount > 0,
        folder = folder
    )
}

class DownloadsViewModel(
    private val downloadManager: DownloadManager,
    private val audioPlayerQueue: AudioPlayerQueue
) : ViewModel() {
    val downloads: StateFlow<List<DownloadItem>> = downloadManager.downloadsFlow.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val uiState = combine(downloadManager.downloadsFlow, downloadManager.downloadFolder) { items, folder ->
        downloadsUiState(items, folder, downloadManager::coverBytesFor)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DownloadsUiState())

    fun downloadTrack(track: MetadataTrack) {
        downloadManager.enqueue(track)
    }

    fun downloadTracks(tracks: List<MetadataTrack>) {
        tracks.forEach { track ->
            downloadManager.enqueue(track)
        }
    }

    fun playTrack(id: String) {
        loadPlayableDownloads(startId = id, shuffle = false)
    }

    fun playAll(shuffle: Boolean = false) {
        loadPlayableDownloads(startId = null, shuffle = shuffle)
    }

    private fun loadPlayableDownloads(startId: String?, shuffle: Boolean) {
        viewModelScope.launch {
            val candidates = downloadManager.downloadsFlow.value
                .filter { it.status == DownloadStatus.Completed && !it.savedLocation.isNullOrBlank() }
                .sortedWith(DownloadItemComparator)
            if (candidates.isEmpty()) return@launch
            val available = withContext(Dispatchers.Default) {
                candidates.filter { downloadedFileExists(it.savedLocation.orEmpty()) }
            }
            if (available.size != candidates.size) {
                downloadManager.refreshAvailability()
            }
            if (available.isEmpty()) return@launch
            val ordered = if (shuffle) available.shuffled() else available
            val startPosition = if (startId != null) {
                val found = ordered.indexOfFirst { it.id == startId }
                if (found < 0) return@launch
                found
            } else {
                0
            }
            val entries = ordered.mapNotNull { item ->
                val location = item.savedLocation ?: return@mapNotNull null
                item.toQueueEntry(coverBytes = downloadManager.coverBytesFor(location))
            }
            if (entries.isEmpty()) return@launch
            audioPlayerQueue.load(
                entries = entries,
                autoPlay = true,
                startPosition = startPosition.coerceIn(0, entries.lastIndex),
                collectionEntry = null
            )
        }
    }

    fun cancel(id: String) {
        downloadManager.cancel(id)
    }

    fun retry(id: String) {
        downloadManager.retry(id)
    }

    fun remove(id: String) {
        downloadManager.remove(id)
    }

    fun clearFailed() {
        downloadManager.clearFailed()
    }
}
