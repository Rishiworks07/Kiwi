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

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.spotube.spotube.core.navigation.NavigationCommands
import org.spotube.spotube.core.navigation.Routes

data class PodcastsUiState(
    val subscriptions: List<PodcastShow> = emptyList(),
    val results: List<PodcastShow> = emptyList(),
    val query: String = "",
    val lastSearchedQuery: String = "",
    val isSearching: Boolean = false,
    val hasError: Boolean = false,
    val isDirectFeedUrl: Boolean = false,
) {
    val subscribedUrls: Set<String>
        get() = subscriptions.mapTo(hashSetOf()) { it.feedUrl }
}

@OptIn(FlowPreview::class)
class PodcastsViewModel(
    private val repository: PodcastRepository,
    private val navigationCommands: NavigationCommands,
) : ViewModel() {
    val searchFieldState = TextFieldState()

    private val searchResults = MutableStateFlow<List<PodcastShow>>(emptyList())
    private val lastSearchedQuery = MutableStateFlow("")
    private val isSearching = MutableStateFlow(false)
    private val hasError = MutableStateFlow(false)
    private var searchJob: Job? = null

    private val queryFlow = snapshotFlow { searchFieldState.text.toString() }
        .map { it.trim() }
        .distinctUntilChanged()

    private data class SearchMeta(
        val results: List<PodcastShow>,
        val lastQuery: String,
        val loading: Boolean,
        val error: Boolean,
    )

    private val searchMetaFlow = combine(
        searchResults,
        lastSearchedQuery,
        isSearching,
        hasError,
    ) { results, lastQuery, loading, error ->
        SearchMeta(results, lastQuery, loading, error)
    }

    val uiState: StateFlow<PodcastsUiState> = combine(
        repository.subscriptionsFlow,
        searchMetaFlow,
        queryFlow,
    ) { subscriptions, meta, query ->
        PodcastsUiState(
            subscriptions = subscriptions,
            results = meta.results,
            query = query,
            lastSearchedQuery = meta.lastQuery,
            isSearching = meta.loading,
            hasError = meta.error,
            isDirectFeedUrl = isSafeHttpUrl(query),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PodcastsUiState(),
    )

    private val subscriptionMutex = Mutex()

    init {
        viewModelScope.launch {
            queryFlow
                .debounce(450L)
                .collect { query ->
                    when {
                        query.isEmpty() -> clearResults()
                        isSafeHttpUrl(query) -> {
                            searchJob?.cancel()
                            searchResults.value = emptyList()
                            lastSearchedQuery.value = ""
                            isSearching.value = false
                            hasError.value = false
                        }
                        query.length >= 2 -> runSearch(query)
                    }
                }
        }
    }

    fun submit() {
        val query = searchFieldState.text.toString().trim()
        if (query.isEmpty()) {
            clearResults()
            return
        }
        if (isSafeHttpUrl(query)) {
            navigationCommands.navigateTo(Routes.PodcastShow(feedUrl = query))
            return
        }
        runSearch(query)
    }

    fun clearSearch() {
        searchFieldState.setTextAndPlaceCursorAtEnd("")
        clearResults()
    }

    fun openShow(show: PodcastShow) {
        navigationCommands.navigateTo(
            Routes.PodcastShow(
                feedUrl = show.feedUrl,
                title = show.title,
                artworkUrl = show.artworkUrl,
                author = show.author,
            )
        )
    }

    fun toggleSubscription(show: PodcastShow) {
        viewModelScope.launch {
            subscriptionMutex.withLock {
                val currentlySubscribed = repository.subscriptionsFlow.first()
                    .any { it.feedUrl == show.feedUrl }
                if (currentlySubscribed) {
                    repository.unsubscribe(show.feedUrl)
                } else {
                    repository.subscribe(show)
                }
            }
        }
    }

    private fun runSearch(query: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            isSearching.value = true
            hasError.value = false
            val result = repository.search(query)
            result.fold(
                onSuccess = { shows ->
                    searchResults.value = shows
                    lastSearchedQuery.value = query
                    hasError.value = false
                },
                onFailure = {
                    searchResults.value = emptyList()
                    lastSearchedQuery.value = query
                    hasError.value = true
                },
            )
            isSearching.value = false
        }
    }

    private fun clearResults() {
        searchJob?.cancel()
        searchResults.value = emptyList()
        lastSearchedQuery.value = ""
        isSearching.value = false
        hasError.value = false
    }
}
