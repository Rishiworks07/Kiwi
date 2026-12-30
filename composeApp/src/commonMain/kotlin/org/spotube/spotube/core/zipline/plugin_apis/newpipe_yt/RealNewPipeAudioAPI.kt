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

package org.spotube.spotube.core.zipline.plugin_apis.newpipe_yt

import org.spotube.plugin_interfaces.plugin_apis.audio.AudioAPI
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioFormat
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioQuality
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioSource
import org.spotube.plugin_interfaces.plugin_apis.metadata.common.Thumbnail
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.core.newpipe.NewPipeService
import org.spotube.spotube.core.newpipe.SearchKind
import org.spotube.spotube.core.newpipe.VideoSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.component.KoinComponent
import kotlin.time.Duration.Companion.seconds

class RealNewPipeAudioAPI : AudioAPI, KoinComponent {
    private val logger by injectLogger<RealNewPipeAudioAPI>()
    private val newPipeService = NewPipeService()

    companion object {
        private val youtubeIDRegex = Regex("^[a-zA-Z0-9_-]{11}$")
        private val isrcRegex = Regex("^[A-Z]{2}[A-Z0-9]{3}\\d{7}$")
        private const val minConfidence = 0.3f
        private const val minFallbackConfidence = 0.2f
        private const val confidentMatch = 0.6f
        private const val UNREQUESTED_VARIANT_PENALTY = 0.35f
        private val VARIANT_KEYWORDS = listOf(
            "cover",
            "remix",
            "live",
            "acoustic",
            "instrumental",
            "karaoke",
            "slowed",
            "reverb",
            "8d",
            "nightcore",
            "reaction",
            "parody",
            "mashup",
            "tutorial",
            "sped up",
        )
    }

    private val isrcProvider = ISRCProviders()

    private fun normalize(value: String): String =
        value.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private fun containsWholePhrase(haystack: String, needle: String): Boolean {
        if (haystack.isEmpty() || needle.isEmpty()) return false
        return " $haystack ".contains(" $needle ")
    }

    private fun variantKeywordsIn(normalizedText: String): Set<String> =
        VARIANT_KEYWORDS.filterTo(hashSetOf()) { containsWholePhrase(normalizedText, it) }

    /** Drops "(feat. X)", "[Remastered]" style suffixes so the core title can be matched. */
    private fun coreTitle(title: String): String =
        normalize(title.replace(Regex("[(\\[].*?[)\\]]"), " "))

    internal fun transformVideo(track: MetadataTrack, video: VideoSearchResult): AudioSource.Basic {
        var confidence = 0f

        val videoTitle = normalize(video.title)
        val rawTrackTitle = normalize(track.title)
        val isTopicChannel = video.uploader.trim().endsWith("- Topic", ignoreCase = true)
        val uploader = normalize(video.uploader.replace(Regex("(?i)\\s*-\\s*topic$"), ""))
        val artistNames = track.artists.map { normalize(it.name) }.filter { it.isNotEmpty() }
        val title = coreTitle(track.title)

        val videoTokens = videoTitle.split(' ').filter { it.isNotEmpty() }.toSet()
        val titleTokens = title.split(' ').filter { it.isNotEmpty() }
        val isTitleMatch = titleTokens.isNotEmpty() &&
            (containsWholePhrase(videoTitle, title) || titleTokens.all { it in videoTokens })
        val isArtistInTitle = artistNames.any { containsWholePhrase(videoTitle, it) }
        val isAlbumInTitle = track.album?.title?.let { normalize(it) }
            ?.takeIf { it.isNotEmpty() }?.let { containsWholePhrase(videoTitle, it) } ?: false
        val isUploaderMatch = uploader.isNotEmpty() && artistNames.any {
            containsWholePhrase(uploader, it) || containsWholePhrase(it, uploader)
        }
        // Unknown duration (0) must neither reward nor punish
        val durationDiff = if (video.durationMs > 0) kotlin.math.abs(video.durationMs - track.durationMs) else Long.MAX_VALUE

        if (isTitleMatch) confidence += 0.3f
        if (isUploaderMatch) confidence += 0.3f
        if (durationDiff <= 10_000) confidence += 0.2f
        else if (durationDiff <= 30_000) confidence += 0.1f
        if (isArtistInTitle) confidence += 0.1f
        if (isAlbumInTitle) confidence += 0.1f
        // Auto-generated "Artist - Topic" uploads are the studio audio, preferred over videos
        if (isTopicChannel && isUploaderMatch) confidence += 0.1f

        val requestedVariants = variantKeywordsIn(rawTrackTitle)
        val videoVariants = variantKeywordsIn(videoTitle)
        val unrequestedVariants = videoVariants - requestedVariants
        if (unrequestedVariants.isNotEmpty()) {
            confidence -= UNREQUESTED_VARIANT_PENALTY
        } else if (requestedVariants.isNotEmpty() && requestedVariants.any { it in videoVariants }) {
            confidence += 0.15f
        }
        confidence = confidence.coerceIn(0f, 1f)

        logger.i {
            "[Match] video id=${video.id} title='${video.title}' uploader='${video.uploader}' " +
                "durationMs=${video.durationMs} url=${video.url}\n" +
                "        vs track title='${track.title}' artists=${track.artists.map { it.name }} " +
                "album='${track.album?.title}' durationMs=${track.durationMs}\n" +
                "        normalized: videoTitle='$videoTitle' uploader='$uploader' coreTitle='$title' artists=$artistNames\n" +
                "        titleMatch=$isTitleMatch uploaderMatch=$isUploaderMatch topic=$isTopicChannel " +
                "artistInTitle=$isArtistInTitle albumInTitle=$isAlbumInTitle durationDiffMs=$durationDiff " +
                "=> confidence=$confidence"
        }

        return AudioSource.Basic(
            id = video.id,
            title = video.title,
            artist = video.uploader,
            album = null,
            thumbnails = listOf(
                Thumbnail(
                    url = video.thumbnailUrl,
                    width = 300,
                    height = 300)
            ),
            externalUri = "https://www.youtube.com/watch?v=${video.id}",
            confidence = confidence)
    }

    override val supportedQualities: List<AudioFormat> = listOf(
        AudioFormat(
            codec = "opus", container = "webm", qualities = listOf(
                AudioQuality.Lossy(bitrate = 44_000),
                AudioQuality.Lossy(bitrate = 96_000),
                AudioQuality.Lossy(bitrate = 128_000),
                AudioQuality.Lossy(bitrate = 256_000))
        ), AudioFormat(
            codec = "aac", container = "mp4", qualities = listOf(
                AudioQuality.Lossy(bitrate = 44_000),
                AudioQuality.Lossy(bitrate = 96_000),
                AudioQuality.Lossy(bitrate = 128_000),
                AudioQuality.Lossy(bitrate = 256_000))
        )
    )

    private fun extractYouTubeVideoId(rawUrl: String): String? {
        val parsed = runCatching { io.ktor.http.Url(rawUrl) }.getOrNull() ?: return null
        val host = parsed.host.lowercase()
        val candidate = when {
            host == "youtu.be" -> parsed.encodedPath.trim('/').substringBefore('/')
            host == "youtube.com" || host.endsWith(".youtube.com") -> {
                parsed.parameters["v"]
                    ?: Regex("^/(?:shorts|embed|live)/([^/]+)").find(parsed.encodedPath)?.groupValues?.get(1)
            }
            else -> null
        }
        return candidate?.takeIf { youtubeIDRegex.matches(it) }
    }

    private fun Throwable.isTerminalSearchError(): Boolean =
        generateSequence(this) { it.cause }.take(6).any { t ->
            val type = t::class.simpleName.orEmpty().lowercase()
            val msg = t.message.orEmpty().lowercase()
            "recaptcha" in type ||
                "unknownhost" in type ||
                "connectexception" in type ||
                "noroutetohost" in type ||
                "sockettimeout" in type ||
                "429" in msg ||
                "too many requests" in msg ||
                "sign in to confirm" in msg ||
                "not a bot" in msg ||
                "unable to resolve host" in msg ||
                "network is unreachable" in msg
        }

    private fun isYouTubeUri(uri: String?): Boolean {
        if (uri.isNullOrBlank()) return false
        val lower = uri.lowercase()
        return "youtube.com" in lower || "youtu.be" in lower
    }

    override suspend fun getStreamsByTrack(track: MetadataTrack): List<AudioSource> {
        val directVideoId = track.externalUri?.let(::extractYouTubeVideoId)
            ?: track.id.takeIf { youtubeIDRegex.matches(it) && (track.externalUri.isNullOrBlank() || isYouTubeUri(track.externalUri)) }

        logger.i {
            "Searching streams for track(${track.id}): ${track.title} by ${
                track.artists.joinToString(
                    ", "
                ) { it.name }
            }"
        }
        if (directVideoId != null) {
            logger.i { "Track has YouTube ID ($directVideoId), fetching video info directly" }
            val direct = runCatching { newPipeService.getVideoInfo(directVideoId) }
                .onFailure {
                    if (it is CancellationException) throw it
                    logger.w(it) { "Direct YouTube lookup failed for $directVideoId; falling back to search" }
                }
                .getOrNull()
            if (direct != null && direct.audioStreams.isNotEmpty()) {
                return listOf(
                    AudioSource.Streamed(
                        id = direct.id,
                        title = direct.title,
                        artist = direct.uploader,
                        album = null,
                        thumbnails = listOf(
                            Thumbnail(
                                url = direct.thumbnailUrl,
                                width = 300,
                                height = 300
                            )
                        ),
                        externalUri = "https://www.youtube.com/watch?v=${direct.id}",
                        confidence = 1.0f,
                        streams = direct.audioStreams
                    )
                )
            }
        }

        logger.d {
            "[Search] input track id=${track.id} title='${track.title}' artists=${track.artists.map { it.name }} " +
                "album='${track.album?.title}' durationMs=${track.durationMs} trackIsrc=${track.isrcCode} " +
                "externalUri=${track.externalUri}"
        }
        val trackIsrc = track.isrcCode
            ?.trim()?.uppercase()?.replace("-", "")
            ?.takeIf { isrcRegex.matches(it) }

        val artistText = track.artists.joinToString(" ") { it.name }.trim()
        val firstArtist = track.artists.firstOrNull()?.name?.trim().orEmpty()
        val plainTitle = track.title.replace(Regex("[(\\[].*?[)\\]]"), " ").replace(Regex("\\s+"), " ").trim()

        // Ordered fast-first: direct YouTube metadata searches resolve ~95% of songs without
        // blocking on third-party ISRC APIs. If the track already carries an ISRC, use it first;
        // otherwise only ask ISRC providers (capped at 4 s) if the initial searches miss.
        val initialPlan = buildList {
            if (trackIsrc != null) add("isrc" to (trackIsrc to SearchKind.SONGS))
            add("songs: title+artist" to ("${track.title} $artistText".trim() to SearchKind.SONGS))
            if (plainTitle.isNotEmpty() && firstArtist.isNotEmpty() && plainTitle != track.title) {
                add("songs: plain title+first artist" to ("$plainTitle $firstArtist" to SearchKind.SONGS))
            }
        }

        val sources = linkedMapOf<String, AudioSource.Basic>()
        val searched = mutableSetOf<Pair<String, SearchKind>>()
        val textSearchResults = linkedMapOf<String, AudioSource.Basic>()
        var hitTerminalError = false

        suspend fun runStage(stage: String, request: Pair<String, SearchKind>) {
            if (hitTerminalError || sources.values.any { it.confidence >= confidentMatch }) return
            if (!searched.add(request)) return
            val (query, kind) = request
            val rawResult = runCatching { newPipeService.searchVideos(query, kind) }
            val err = rawResult.exceptionOrNull()
            if (err is CancellationException) throw err
            if (err != null) {
                logger.w(err) { "[Search] stage '$stage' failed for query '$query' ($kind)" }
                if (err.isTerminalSearchError()) {
                    hitTerminalError = true
                }
                return
            }
            val raw = rawResult.getOrDefault(emptyList())
            val scored = raw.map { transformVideo(track, it) }
            logger.d {
                "[Search] stage '$stage' query='$query' kind=$kind -> ${raw.size} results, " +
                    "best=${scored.maxOfOrNull { it.confidence }}"
            }
            if (stage != "isrc") scored.forEach { if (it.id !in textSearchResults) textSearchResults[it.id] = it }
            scored.forEach { s ->
                val existing = sources[s.id]
                if (existing == null || existing.confidence < s.confidence) sources[s.id] = s
            }
        }

        for ((stage, request) in initialPlan) {
            currentCoroutineContext().ensureActive()
            runStage(stage, request)
            if (hitTerminalError || sources.values.any { it.confidence >= confidentMatch }) break
        }

        if (!hitTerminalError && sources.values.none { it.confidence >= confidentMatch }) {
            if (trackIsrc == null) {
                val lookedUpIsrc = withTimeoutOrNull(4.seconds) { isrcProvider.auto(track) }
                    ?.trim()?.uppercase()?.replace("-", "")
                    ?.takeIf { isrcRegex.matches(it) }
                if (lookedUpIsrc != null) {
                    currentCoroutineContext().ensureActive()
                    runStage("isrc", lookedUpIsrc to SearchKind.SONGS)
                }
            }
            val fallbackPlan = listOf(
                "videos: title+artist" to ("${track.title} $artistText".trim() to SearchKind.VIDEOS),
                "songs: title only" to (plainTitle.ifEmpty { track.title } to SearchKind.SONGS)
            )
            for ((stage, request) in fallbackPlan) {
                currentCoroutineContext().ensureActive()
                runStage(stage, request)
                if (hitTerminalError || sources.values.any { it.confidence >= confidentMatch }) break
            }
        }

        val ranked = sources.values.sortedByDescending { it.confidence }
        val matched = ranked.filter { it.confidence >= minConfidence }
        logger.i { "[Search] ${matched.size} of ${ranked.size} candidates have confidence >= $minConfidence" }
        logger.i {
            "[Search] final ranking:\n" + matched.take(5).mapIndexed { i, s ->
                "        #$i ${s.id} conf=${s.confidence} '${s.title}' by '${s.artist}'"
            }.joinToString("\n")
        }

        if (matched.isNotEmpty()) return matched.take(5)

        // Nothing cleared minConfidence; reject zero/near-zero noise instead of playing random songs.
        val fallback = textSearchResults.values.asSequence()
            .filter { it.confidence >= minFallbackConfidence }
            .sortedByDescending { it.confidence } // stable: ties keep YouTube's relevance order
            .take(5)
            .toList()
        if (fallback.isNotEmpty()) {
            logger.w {
                "[Search] no confident match for '${track.title}'; falling back to best guesses: " +
                    fallback.joinToString { "${it.id} conf=${it.confidence} '${it.title}'" }
            }
        } else {
            logger.w { "[Search] no viable match (>= $minFallbackConfidence) found for '${track.title}'" }
        }
        return fallback
    }

    override suspend fun search(query: String): List<AudioSource> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val results = linkedMapOf<String, AudioSource.Basic>()
        for (kind in listOf(SearchKind.SONGS, SearchKind.VIDEOS)) {
            currentCoroutineContext().ensureActive()
            val foundResult = runCatching { newPipeService.searchVideos(trimmed, kind) }
            val err = foundResult.exceptionOrNull()
            if (err is CancellationException) throw err
            if (err != null) {
                logger.w(err) { "[Search] failed for query '$trimmed' ($kind)" }
                if (err.isTerminalSearchError()) break
                continue
            }
            val found = foundResult.getOrDefault(emptyList())
            for (video in found) {
                if (video.id in results) continue
                results[video.id] = AudioSource.Basic(
                    id = video.id,
                    title = video.title,
                    artist = video.uploader,
                    album = null,
                    thumbnails = listOf(
                        Thumbnail(
                            url = video.thumbnailUrl,
                            width = 300,
                            height = 300
                        )
                    ),
                    externalUri = "https://www.youtube.com/watch?v=${video.id}",
                    confidence = 1f
                )
            }
        }
        return results.values.take(20)
    }

    override suspend fun getStreamsOfAudioSource(source: AudioSource.Basic): List<AudioSource.Streamed> {
        return newPipeService.getVideoInfo(source.id).let { videoInfo ->
            listOf(
                AudioSource.Streamed(
                    id = videoInfo.id,
                    title = videoInfo.title,
                    artist = videoInfo.uploader,
                    album = null,
                    thumbnails = listOf(
                        Thumbnail(
                            url = videoInfo.thumbnailUrl,
                            width = 300,
                            height = 300)
                    ),
                    externalUri = "https://www.youtube.com/watch?v=${videoInfo.id}",
                    confidence = source.confidence,
                    streams = videoInfo.audioStreams
                )
            )
        }
    }
}