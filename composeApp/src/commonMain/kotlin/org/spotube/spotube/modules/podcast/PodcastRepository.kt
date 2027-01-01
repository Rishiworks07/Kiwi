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

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.spotube.spotube.AppBuildInfo
import org.spotube.spotube.core.db.DatabaseKeys
import org.spotube.spotube.core.network.HttpClientFactory
import org.spotube.spotube.core.network.HttpJson
import org.spotube.spotube.core.ui.misc.AppErrorMapper
import kotlin.time.Clock

/**
 * Manages podcast discovery (Apple iTunes Search API), RSS feed fetching, and locally persisted
 * subscriptions in [org.spotube.spotube.core.db.Database.podcastsDataStore].
 */
class PodcastRepository(
    private val store: DataStore<Preferences>,
    private val httpClientFactory: HttpClientFactory,
) {
    private val json: Json = HttpJson

    val subscriptionsFlow: Flow<List<PodcastShow>> = store.data
        .map { prefs ->
            prefs[DatabaseKeys.PODCASTS_STATE_KEY]?.let { raw ->
                runCatching { json.decodeFromString<List<PodcastShow>>(raw) }
                    .getOrDefault(emptyList())
            } ?: emptyList()
        }
        // Corrupt preferences degrade cleanly to no subscriptions instead of crashing collectors.
        .catch { emit(emptyList()) }

    fun isSubscribed(feedUrl: String): Flow<Boolean> {
        val normalized = feedUrl.trim()
        return subscriptionsFlow.map { list -> list.any { it.feedUrl == normalized } }
    }

    suspend fun subscribe(show: PodcastShow) {
        val normalizedUrl = show.feedUrl.trim()
        if (!isSafeHttpUrl(normalizedUrl)) return
        mutate { list ->
            val sanitized = show.copy(
                feedUrl = normalizedUrl,
                subscribedAtEpochMs = show.subscribedAtEpochMs.takeIf { it > 0L }
                    ?: Clock.System.now().toEpochMilliseconds(),
            )
            val existingIndex = list.indexOfFirst { it.feedUrl == normalizedUrl }
            if (existingIndex >= 0) {
                list.toMutableList().apply { set(existingIndex, sanitized) }
            } else {
                listOf(sanitized) + list
            }
        }
    }

    suspend fun unsubscribe(feedUrl: String) {
        val normalized = feedUrl.trim()
        mutate { list -> list.filterNot { it.feedUrl == normalized } }
    }

    suspend fun search(
        query: String,
        countryCode: String? = null,
        limit: Int = SEARCH_LIMIT,
    ): Result<List<PodcastShow>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())
        val normalizedCountry = countryCode?.trim()?.lowercase()?.takeIf { it.length == 2 }
        val safeLimit = limit.coerceIn(1, 50)
        return try {
            val response = httpClientFactory.default.get(ITUNES_SEARCH_URL) {
                header(HttpHeaders.UserAgent, PODCAST_USER_AGENT)
                header(HttpHeaders.Accept, "application/json")
                parameter("media", "podcast")
                parameter("entity", "podcast")
                if (normalizedCountry != null) parameter("country", normalizedCountry)
                parameter("limit", safeLimit)
                parameter("term", trimmed)
            }
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("Search failed (HTTP ${response.status.value})"))
            }
            val parsed = withContext(Dispatchers.Default) {
                json.decodeFromString<ItunesSearchResponse>(response.bodyAsText())
            }
            val shows = parsed.results.mapNotNull { item ->
                val feedUrl = item.feedUrl?.trim()?.takeIf(::isSafeHttpUrl) ?: return@mapNotNull null
                val title = item.collectionName?.trim().orEmpty().ifEmpty { return@mapNotNull null }
                val artwork = item.artworkUrl600?.trim()?.takeIf(::isSafeHttpUrl)
                    ?: item.artworkUrl100?.trim()?.takeIf(::isSafeHttpUrl)
                    .orEmpty()
                PodcastShow(
                    feedUrl = feedUrl,
                    title = title,
                    author = item.artistName?.trim().orEmpty(),
                    artworkUrl = artwork,
                    category = item.primaryGenreName?.trim().orEmpty(),
                )
            }
            Result.success(deduplicatePodcastShows(shows))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(AppErrorMapper.friendlySummary(e.message), e))
        }
    }

    suspend fun fetchFeed(feedUrl: String, fallbackShow: PodcastShow? = null): Result<PodcastFeed> {
        val normalized = feedUrl.trim()
        if (!isSafeHttpUrl(normalized)) {
            return Result.failure(IllegalArgumentException("Invalid RSS feed URL"))
        }
        return try {
            val response = httpClientFactory.default.get(normalized) {
                header(HttpHeaders.UserAgent, PODCAST_USER_AGENT)
                header(HttpHeaders.Accept, RSS_ACCEPT_HEADER)
            }
            if (!response.status.isSuccess()) {
                return Result.failure(IllegalStateException("Feed returned HTTP ${response.status.value}"))
            }
            val xml = response.bodyAsText()
            val feed = withContext(Dispatchers.Default) {
                PodcastFeedParser.parse(normalized, xml, fallbackShow)
            }
            Result.success(feed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(AppErrorMapper.friendlySummary(e.message), e))
        }
    }

    private suspend fun mutate(transform: (List<PodcastShow>) -> List<PodcastShow>) {
        store.edit { prefs ->
            val current = prefs[DatabaseKeys.PODCASTS_STATE_KEY]?.let { raw ->
                runCatching { json.decodeFromString<List<PodcastShow>>(raw) }.getOrNull()
            } ?: emptyList()
            prefs[DatabaseKeys.PODCASTS_STATE_KEY] = json.encodeToString(transform(current))
        }
    }

    @Serializable
    private data class ItunesSearchResponse(
        val results: List<ItunesPodcastResult> = emptyList(),
    )

    @Serializable
    private data class ItunesPodcastResult(
        val collectionName: String? = null,
        val artistName: String? = null,
        val feedUrl: String? = null,
        val artworkUrl100: String? = null,
        val artworkUrl600: String? = null,
        val primaryGenreName: String? = null,
    )

    private companion object {
        const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
        const val SEARCH_LIMIT = 20
        val PODCAST_USER_AGENT = "KIWI/${AppBuildInfo.VERSION}"
        const val RSS_ACCEPT_HEADER = "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.8"
    }
}

/**
 * Apple's iTunes Search API occasionally returns duplicate entries pointing at the same RSS feed
 * (for example, region or repackaged listings). Keep the first match in API relevance order so
 * Compose lazy lists never crash on duplicate keys.
 */
internal fun deduplicatePodcastShows(shows: List<PodcastShow>): List<PodcastShow> =
    shows.distinctBy { it.feedUrl.trim() }
