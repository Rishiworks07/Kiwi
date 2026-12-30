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

package org.spotube.spotube.core.newpipe

import org.spotube.plugin_interfaces.plugin_apis.audio.AudioStream
import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol
import co.touchlab.kermit.Logger
import org.spotube.spotube.core.server.describeForLog
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** NewPipe reports durations in seconds (-1 when unknown). */
private fun secondsToMs(seconds: Long): Long = if (seconds > 0) seconds * 1000 else 0

/**
 * Serializes NewPipe's stream extraction around `YoutubeJavaScriptPlayerManager`, whose static
 * throttling-parameter HashMap is unsynchronized and whose JS error fields latch permanently
 * until `clearAllCaches()` is called.
 */
private val newPipeJsMutex = Mutex()
private val lastJsCacheResetMs = AtomicLong(0L)
private const val JS_CACHE_RESET_COOLDOWN_MS = 60_000L

private fun Throwable.shouldResetJsCaches(): Boolean {
    val msg = generateSequence(this) { it.cause }.take(6)
        .mapNotNull { it.message }
        .joinToString(" ")
        .lowercase()
    return this is ParsingException ||
        "signature" in msg ||
        "throttl" in msg ||
        "decipher" in msg ||
        "player js" in msg ||
        "403" in msg
}

private fun maybeClearJsCaches(): Boolean {
    val now = System.currentTimeMillis()
    val prev = lastJsCacheResetMs.get()
    if (now - prev < JS_CACHE_RESET_COOLDOWN_MS) return false
    if (!lastJsCacheResetMs.compareAndSet(prev, now)) return false
    runCatching { YoutubeJavaScriptPlayerManager.clearAllCaches() }
    return true
}

private val youtubeVideoIdRegex = Regex("^[a-zA-Z0-9_-]{11}$")

private fun extractVideoId(rawUrl: String): String? = runCatching {
    val parsed = Url(rawUrl)
    val host = parsed.host.lowercase()
    val segments = parsed.pathSegments.filter { it.isNotBlank() }
    val candidate = when {
        host == "youtu.be" -> segments.firstOrNull()
        host.endsWith("youtube.com") -> parsed.parameters["v"] ?: when (segments.firstOrNull()) {
            "shorts", "live", "embed", "v" -> segments.getOrNull(1)
            else -> null
        }
        else -> null
    }
    candidate?.takeIf { youtubeVideoIdRegex.matches(it) }
}.getOrNull()

actual class NewPipeService {
    private val logger = Logger.withTag("NewPipeService")

    private suspend fun <T> runCancellableBlocking(block: () -> T): T = suspendCancellableCoroutine { cont ->
        val token = CallCancellationToken()
        cont.invokeOnCancellation { token.cancel() }
        Dispatchers.IO.dispatch(cont.context) {
            if (token.isCancelled || !cont.isActive) return@dispatch
            try {
                val result = NewPipeDownloader.withCancellationToken(token, block)
                if (cont.isActive) {
                    cont.resume(result)
                }
            } catch (e: CancellationException) {
                if (cont.isActive) cont.resumeWithException(e)
            } catch (e: Throwable) {
                if (token.isCancelled) {
                    if (cont.isActive) {
                        cont.resumeWithException(CancellationException("NewPipe request cancelled", e))
                    }
                } else if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }
        }
    }

    actual suspend fun searchVideos(query: String, kind: SearchKind): List<VideoSearchResult> {
        return runCancellableBlocking {
            val extractor = YouTube.getSearchExtractor(
                query,
                mutableListOf(
                    when (kind) {
                        SearchKind.SONGS -> YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
                        SearchKind.VIDEOS -> YoutubeSearchQueryHandlerFactory.VIDEOS
                    }),
                ""
            )
            extractor.fetchPage()
            val results = extractor.initialPage

            results.items.mapNotNull { item ->
                if (item is StreamInfoItem) {
                    val videoId = extractVideoId(item.url) ?: return@mapNotNull null
                    VideoSearchResult(
                        id = videoId,
                        title = item.name,
                        url = item.url,
                        uploader = item.uploaderName,
                        durationMs = secondsToMs(item.duration),
                        thumbnailUrl = item.thumbnails.firstOrNull()?.url.orEmpty())
                } else {
                    null
                }
            }
        }
    }

    actual suspend fun getVideoInfo(id: String): VideoInfo = newPipeJsMutex.withLock {
        try {
            fetchVideoInfoLocked(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e.shouldResetJsCaches() && maybeClearJsCaches()) {
                logger.w(e) { "[Streams $id] clearing NewPipe JS caches and retrying once" }
                fetchVideoInfoLocked(id)
            } else {
                throw e
            }
        }
    }

    private suspend fun fetchVideoInfoLocked(id: String): VideoInfo {
        return runCancellableBlocking {
            val extractor = YouTube.getStreamExtractor("https://www.youtube.com/watch?v=$id")
            extractor.fetchPage()

            // Prevent unbounded growth of NewPipe's static throttling parameter cache over long sessions.
            if (YoutubeJavaScriptPlayerManager.getThrottlingParametersCacheSize() > 512) {
                runCatching { YoutubeJavaScriptPlayerManager.clearThrottlingParametersCache() }
            }

            logger.d {
                "[Streams $id] '${extractor.name}' raw audioStreams=${extractor.audioStreams.size} " +
                    "dash=${extractor.dashMpdUrl.isNotBlank()} hls=${extractor.hlsUrl.isNotBlank()} " +
                    "videoStreams=${extractor.videoStreams.size}"
            }

            val originalOrUntyped = extractor.audioStreams.filter { stream ->
                val type = stream.audioTrackType?.name
                type == null || type.equals("ORIGINAL", ignoreCase = true)
            }
            val candidateAudioStreams = originalOrUntyped.ifEmpty { extractor.audioStreams }
            val audioStreams = candidateAudioStreams
                .mapNotNull { stream ->
                    val format = stream.format ?: return@mapNotNull null
                    // Non-URL content is an inline manifest, not something a player or downloader can fetch.
                    if (!stream.isUrl || stream.content.isNullOrBlank()) return@mapNotNull null
                    AudioStream.Lossy(
                        url = stream.content,
                        codec = normalizeCodec(stream.codec),
                        container = normalizeContainer(format.suffix),
                        bitrate = stream.bitrate.coerceAtLeast(0),
                        protocol = stream.deliveryMethod.toProtocol())
                } + buildList {
                if (extractor.dashMpdUrl.isNotBlank()) add(
                    AudioStream.Lossy(
                        url = extractor.dashMpdUrl,
                        codec = "aac",
                        container = "mp4",
                        bitrate = 128_000,
                        protocol = StreamProtocol.DASH
                    )
                )
                if (extractor.hlsUrl.isNotBlank()) add(
                    AudioStream.Lossy(
                        url = extractor.hlsUrl,
                        codec = "aac",
                        container = "mp4",
                        bitrate = 128_000,
                        protocol = StreamProtocol.HLS
                    )
                )
            }

            val videoStreams = extractor.videoStreams
                .mapNotNull { stream ->
                    val format = stream.format ?: return@mapNotNull null
                    if (!stream.isUrl || stream.content.isNullOrBlank()) return@mapNotNull null
                    AudioStream.Lossy(
                        url = stream.content,
                        codec = normalizeCodec(stream.codec),
                        bitrate = stream.bitrate.coerceAtLeast(0),
                        container = normalizeContainer(format.suffix))
                }
            logger.d {
                "[Streams $id] mapped audio candidates (${audioStreams.size}): " +
                    audioStreams.joinToString { it.describeForLog() }
            }
            VideoInfo(
                id = id,
                title = extractor.name.orEmpty(),
                url = extractor.url.orEmpty(),
                uploader = extractor.uploaderName,
                durationMs = secondsToMs(extractor.length),
                thumbnailUrl = extractor.thumbnails.firstOrNull()?.url.orEmpty(),
                // fallback to video streams if no audio streams are available
                audioStreams = audioStreams.ifEmpty {
                    logger.w {
                        "[Streams $id] no audio streams; falling back to ${videoStreams.size} muxed video streams"
                    }
                    videoStreams
                },
                videoStreams = videoStreams
            )
        }
    }
}

/**
 * NewPipe names AAC "mp4a.40.x" in an "m4a" container, but the plugin advertises (and users pick)
 * "aac"/"mp4". Without this a real AAC stream never matched the preference, and the hard-coded
 * aac/mp4 DASH/HLS manifests always won instead.
 */
private fun DeliveryMethod.toProtocol(): StreamProtocol = when (this) {
    DeliveryMethod.DASH -> StreamProtocol.DASH
    DeliveryMethod.HLS -> StreamProtocol.HLS
    else -> StreamProtocol.PROGRESSIVE
}
