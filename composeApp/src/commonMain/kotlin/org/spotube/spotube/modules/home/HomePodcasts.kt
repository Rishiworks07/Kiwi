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

import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.spotube.modules.podcast.PodcastShow

internal const val SYNTHETIC_PODCASTS_GENRE_ID = "kiwi:podcasts"

internal data class HomePodcastCategory(
    val id: String,
    val title: String,
    val query: String,
)

internal val HOME_PODCAST_CATEGORIES: List<HomePodcastCategory> = listOf(
    HomePodcastCategory(id = "popular", title = "Popular podcasts", query = "podcast"),
    HomePodcastCategory(id = "horror", title = "Horror & stories", query = "horror"),
    HomePodcastCategory(id = "true_crime", title = "True crime", query = "true crime"),
    HomePodcastCategory(id = "comedy", title = "Comedy", query = "comedy"),
    HomePodcastCategory(id = "news", title = "News", query = "news"),
    HomePodcastCategory(id = "technology", title = "Technology", query = "technology"),
)

data class HomePodcastSection(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val shows: List<PodcastShow>,
)

data class HomePodcastsState(
    val subscribed: List<PodcastShow> = emptyList(),
    val topShows: List<PodcastShow> = emptyList(),
    val categorySections: List<HomePodcastSection> = emptyList(),
    val isLoadingCategories: Boolean = false,
    val hasLoadedCategories: Boolean = false,
    val hasError: Boolean = false,
)

internal fun isPodcastGenre(genre: MetadataBrowseGenre): Boolean {
    val id = genre.id.trim().lowercase()
    val name = genre.name.trim().lowercase()
    return id == SYNTHETIC_PODCASTS_GENRE_ID || "podcast" in id || "podcast" in name
}

internal fun isUnsupportedHomeGenre(genre: MetadataBrowseGenre): Boolean {
    val id = genre.id.trim().lowercase()
    val name = genre.name.trim().lowercase()
    return "audiobook" in id || "audiobook" in name
}

internal fun isAllHomeGenre(genre: MetadataBrowseGenre?, index: Int): Boolean {
    if (genre == null) return false
    val id = genre.id.trim().lowercase()
    val name = genre.name.trim().lowercase()
    return id == "all" || name == "all" || index == 0
}

/**
 * Drops unsupported plugin chips (like Audiobooks, which KIWI doesn't have a source for yet)
 * and guarantees a Podcasts chip exists whenever the plugin provides genre tabs.
 */
internal fun sanitizeHomeGenres(rawGenres: List<MetadataBrowseGenre>): List<MetadataBrowseGenre> {
    val filtered = rawGenres.filterNot(::isUnsupportedHomeGenre)
    if (filtered.isEmpty() || filtered.any(::isPodcastGenre)) return filtered

    val insertIndex = filtered.indexOfFirst {
        it.id.equals("music", ignoreCase = true) || it.name.equals("music", ignoreCase = true)
    }.let { idx -> if (idx >= 0) idx + 1 else filtered.size }

    val synthetic = MetadataBrowseGenre(id = SYNTHETIC_PODCASTS_GENRE_ID, name = "Podcasts")
    return filtered.toMutableList().apply { add(insertIndex, synthetic) }
}

/** Drops home sections whose items were omitted by the metadata plugin (e.g. Spotify shows). */
internal fun filterNonEmptySections(sections: List<MetadataBrowseSection>?): List<MetadataBrowseSection> =
    sections.orEmpty().filter { it.items.isNotEmpty() }
