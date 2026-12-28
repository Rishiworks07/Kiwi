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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue

data class PodcastDetailUiState(
    val show: PodcastShow,
    val episodes: List<PodcastEpisode> = emptyList(),
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val isSubscribed: Boolean = false,
)

class PodcastDetailViewModel(
    private val feedUrl: String,
    initialTitle: String,
    initialArtworkUrl: String,
    initialAuthor: String,
    private val repository: PodcastRepository,
    private val audioPlayerQueue: AudioPlayerQueue,
) : ViewModel() {
    private val initialShow = PodcastShow(
        feedUrl = feedUrl.trim(),
        title = initialTitle.ifBlank { feedUrl.trim() },
        artworkUrl = initialArtworkUrl,
        author = initialAuthor,
    )

    private val showState = MutableStateFlow(initialShow)
    private val episodesState = MutableStateFlow<List<PodcastEpisode>>(emptyList())
    private val isLoadingState = MutableStateFlow(true)
    private val loadFailedState = MutableStateFlow(false)

    val uiState: StateFlow<PodcastDetailUiState> = combine(
        showState,
        episodesState,
        isLoadingState,
        loadFailedState,
        repository.isSubscribed(feedUrl),
    ) { show, episodes, isLoading, loadFailed, isSubscribed ->
        PodcastDetailUiState(
            show = show,
            episodes = episodes,
            isLoading = isLoading,
            loadFailed = loadFailed,
            isSubscribed = isSubscribed,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PodcastDetailUiState(show = initialShow),
    )

    private var loadFeedJob: Job? = null
    private val subscriptionMutex = Mutex()

    init {
        loadFeed()
    }

    fun loadFeed() {
        loadFeedJob?.cancel()
        loadFeedJob = viewModelScope.launch {
            isLoadingState.value = true
            loadFailedState.value = false
            val result = repository.fetchFeed(feedUrl, fallbackShow = showState.value)
            result.fold(
                onSuccess = { feed ->
                    showState.value = feed.show
                    episodesState.value = feed.episodes
                    loadFailedState.value = false
                },
                onFailure = {
                    loadFailedState.value = true
                },
            )
            isLoadingState.value = false
        }
    }

    fun toggleSubscription() {
        viewModelScope.launch {
            subscriptionMutex.withLock {
                val subscribed = repository.isSubscribed(feedUrl).first()
                if (subscribed) {
                    repository.unsubscribe(feedUrl)
                } else {
                    repository.subscribe(showState.value)
                }
            }
        }
    }

    fun playEpisode(episode: PodcastEpisode) {
        viewModelScope.launch {
            val list = episodesState.value
            val startIndex = list.indexOfFirst { it.id == episode.id }.coerceAtLeast(0)
            val entries = if (list.isNotEmpty()) {
                list.map { it.toQueueEntry() }
            } else {
                listOf(episode.toQueueEntry())
            }
            audioPlayerQueue.load(
                entries = entries,
                autoPlay = true,
                startPosition = startIndex,
                collectionEntry = null,
            )
        }
    }

    fun addEpisodeToQueue(episode: PodcastEpisode) {
        viewModelScope.launch {
            audioPlayerQueue.addToQueue(episode.toQueueEntry())
        }
    }
}
