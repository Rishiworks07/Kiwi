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

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationResult
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.PaginationStrategy
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.modules.plugin.PluginManager
import org.spotube.spotube.modules.podcast.PodcastRepository
import org.spotube.spotube.modules.podcast.deduplicatePodcastShows
import org.spotube.spotube.modules.settings.UserSettingsSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.spotube.spotube.core.i18n.getString
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.common_unknown_error

sealed interface HomeScreenState {
    data object Loading : HomeScreenState

    sealed interface Data : HomeScreenState {
        val featuredItems: List<MetadataBrowseItem>
        val genres: List<MetadataBrowseGenre>
        val selectedGenreId: String?
        val browseSections: Map<String, List<MetadataBrowseSection>?>
        val paginationStrategies: Map<String, PaginationStrategy?>

        data class Loaded(
            override val featuredItems: List<MetadataBrowseItem>,
            override val genres: List<MetadataBrowseGenre>,
            override val selectedGenreId: String?,
            override val browseSections: Map<String, List<MetadataBrowseSection>?>,
            override val paginationStrategies: Map<String, PaginationStrategy?>) : Data {
            fun toLoadingMore(): LoadingMore = LoadingMore(
                featuredItems = featuredItems,
                genres = genres,
                selectedGenreId = selectedGenreId,
                browseSections = browseSections,
                paginationStrategies = paginationStrategies)
        }

        data class LoadingMore(
            override val featuredItems: List<MetadataBrowseItem>,
            override val genres: List<MetadataBrowseGenre>,
            override val selectedGenreId: String?,
            override val browseSections: Map<String, List<MetadataBrowseSection>?>,
            override val paginationStrategies: Map<String, PaginationStrategy?>) : Data
    }

    data class Error(val message: String) : HomeScreenState
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeScreenViewModel(
    private val repository: HomeScreenRepository,
    private val pluginManager: PluginManager,
    private val podcastRepository: PodcastRepository,
    private val userSettingsSource: UserSettingsSource,
) : ViewModel(), KoinComponent {
    private val logger by injectLogger<HomeScreenViewModel>()

    private val state = MutableStateFlow<HomeScreenState>(HomeScreenState.Loading)
    val uiState = state.asStateFlow()
    private val _podcastsState = MutableStateFlow(HomePodcastsState())
    val podcastsState: StateFlow<HomePodcastsState> = _podcastsState.asStateFlow()
    private var genreJob: Job? = null
    private var topPodcastsJob: Job? = null
    private var podcastCategoriesJob: Job? = null

    init {
        viewModelScope.launch {
            podcastRepository.subscriptionsFlow.collect { shows ->
                _podcastsState.update { it.copy(subscribed = deduplicatePodcastShows(shows)) }
            }
        }
        viewModelScope.launch {
            pluginManager.selectedMetadataPlugin
                .filterNotNull()
                .flatMapLatest { it.loggedInFlow }
                .distinctUntilChanged().collect {
                    loadInitialData()
                }
        }
    }

    private fun currentCountryCode(): String = userSettingsSource.userSettings.value.country.code

    private fun loadTopPodcasts(force: Boolean = false) {
        if (!force && _podcastsState.value.topShows.isNotEmpty()) return
        if (topPodcastsJob?.isActive == true) return
        val country = currentCountryCode()
        topPodcastsJob = viewModelScope.launch {
            val result = podcastRepository.search(query = "podcast", countryCode = country, limit = 12)
            result.onSuccess { shows ->
                _podcastsState.update { it.copy(topShows = shows) }
            }.onFailure { err ->
                logger.d { "Failed to load top podcasts for Home: ${err.message}" }
            }
        }
    }

    private fun loadPodcastCategories(force: Boolean = false) {
        val current = _podcastsState.value
        if (!force && current.hasLoadedCategories && current.categorySections.isNotEmpty()) return
        if (podcastCategoriesJob?.isActive == true) return
        val country = currentCountryCode()
        _podcastsState.update { it.copy(isLoadingCategories = true, hasError = false) }
        podcastCategoriesJob = viewModelScope.launch {
            val sections = coroutineScope {
                HOME_PODCAST_CATEGORIES.map { category ->
                    async {
                        val shows = podcastRepository.search(
                            query = category.query,
                            countryCode = country,
                            limit = 12,
                        ).getOrNull().orEmpty()
                        if (shows.isEmpty()) null
                        else HomePodcastSection(
                            id = category.id,
                            title = category.title,
                            shows = shows,
                        )
                    }
                }.awaitAll().filterNotNull()
            }
            val topShows = sections.firstOrNull { it.id == "popular" }?.shows
                ?: _podcastsState.value.topShows
            _podcastsState.update {
                it.copy(
                    topShows = topShows,
                    categorySections = sections,
                    isLoadingCategories = false,
                    hasLoadedCategories = true,
                    hasError = sections.isEmpty() && it.subscribed.isEmpty(),
                )
            }
        }
    }

    fun retryPodcasts() {
        loadPodcastCategories(force = true)
    }

    private suspend fun loadInitialData() = runCatching {
        state.value = HomeScreenState.Loading
        val featuredItems = repository.featuredItems() ?: emptyList()
        val genres = sanitizeHomeGenres(repository.genres() ?: emptyList())
        val firstGenre = genres.firstOrNull()
        val firstGenreId = firstGenre?.id
        val browseSections = mutableMapOf<String, List<MetadataBrowseSection>?>()
        val paginationStrategies = mutableMapOf<String, PaginationStrategy?>()
        if (firstGenre != null && firstGenreId != null) {
            if (isPodcastGenre(firstGenre)) {
                browseSections[firstGenreId] = emptyList()
                loadPodcastCategories()
            } else {
                val result = repository.list(firstGenreId)
                browseSections[firstGenreId] = filterNonEmptySections(result?.items)
                paginationStrategies[firstGenreId] = result?.nextPagination
            }
        }
        state.value = HomeScreenState.Data.Loaded(
            featuredItems = featuredItems,
            genres = genres,
            selectedGenreId = firstGenreId,
            browseSections = browseSections,
            paginationStrategies = paginationStrategies)
        loadTopPodcasts()
    }.onFailure { e ->
        if (e is CancellationException) throw e
        logger.e(e) { "Failed to load home screen data" }
        state.value = HomeScreenState.Error(e.message ?: getString(Res.string.common_unknown_error))
    }

    fun selectGenre(genreId: String) {
        val currentState = state.value
        if (currentState is HomeScreenState.Data) {
            state.value = when (currentState) {
                is HomeScreenState.Data.Loaded -> currentState.copy(selectedGenreId = genreId)
                is HomeScreenState.Data.LoadingMore -> currentState.copy(selectedGenreId = genreId)
            }
            val selectedGenre = currentState.genres.firstOrNull { it.id == genreId }
            if (selectedGenre != null && isPodcastGenre(selectedGenre)) {
                loadPodcastCategories()
                return
            }
            if (currentState.browseSections[genreId] == null) {
                genreJob?.cancel()
                genreJob = viewModelScope.launch {
                    try {
                        val result = repository.list(genreId)
                        val current = state.value
                        if (current is HomeScreenState.Data && current.selectedGenreId == genreId) {
                            state.value = HomeScreenState.Data.Loaded(
                                featuredItems = current.featuredItems,
                                genres = current.genres,
                                selectedGenreId = genreId,
                                browseSections = current.browseSections + (genreId to filterNonEmptySections(result?.items)),
                                paginationStrategies = current.paginationStrategies + (genreId to result?.nextPagination)
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        logger.e(e) { "Failed to load genre $genreId" }
                        val current = state.value
                        if (current is HomeScreenState.Data && current.selectedGenreId == genreId) {
                            state.value = HomeScreenState.Data.Loaded(
                                featuredItems = current.featuredItems,
                                genres = current.genres,
                                selectedGenreId = genreId,
                                browseSections = current.browseSections + (genreId to emptyList()),
                                paginationStrategies = current.paginationStrategies
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun loadMoreData() {
        val currentState = state.value
        if (currentState !is HomeScreenState.Data.Loaded) return
        val genreId = currentState.selectedGenreId ?: return
        val selectedGenre = currentState.genres.firstOrNull { it.id == genreId }
        if (selectedGenre != null && isPodcastGenre(selectedGenre)) return
        val pagination = currentState.paginationStrategies[genreId] ?: return
        state.value = currentState.toLoadingMore()
        try {
            val result = repository.list(genreId, pagination)
            val latest = state.value as? HomeScreenState.Data ?: currentState
            val existingSections = latest.browseSections[genreId] ?: emptyList()
            state.value = HomeScreenState.Data.Loaded(
                featuredItems = latest.featuredItems,
                genres = latest.genres,
                selectedGenreId = latest.selectedGenreId,
                browseSections = latest.browseSections + (genreId to (existingSections + filterNonEmptySections(result?.items))),
                paginationStrategies = latest.paginationStrategies + (genreId to result?.nextPagination)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.e(e) { "Failed to load more home screen data" }
            val latest = state.value as? HomeScreenState.Data ?: currentState
            state.value = HomeScreenState.Data.Loaded(
                featuredItems = latest.featuredItems,
                genres = latest.genres,
                selectedGenreId = latest.selectedGenreId,
                browseSections = latest.browseSections,
                paginationStrategies = latest.paginationStrategies
            )
        }
    }

    fun refresh() {
        viewModelScope.launch {
            repository.invalidateCaches()
            _podcastsState.update {
                it.copy(
                    topShows = emptyList(),
                    categorySections = emptyList(),
                    hasLoadedCategories = false,
                    hasError = false,
                )
            }
            loadInitialData()
        }
    }
}
