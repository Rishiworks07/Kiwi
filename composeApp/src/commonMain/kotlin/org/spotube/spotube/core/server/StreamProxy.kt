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

package org.spotube.spotube.core.server

import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.di.injectLogger
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.decodeURLQueryComponent
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.util.cio.ChannelWriteException
import io.ktor.utils.io.ClosedByteChannelException
import io.ktor.utils.io.ClosedWriteChannelException
import io.ktor.utils.io.copyTo
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import org.koin.core.component.KoinComponent
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal class StaleTrackException(val trackId: String) : Exception("Track $trackId is no longer active")

internal fun isTrackRelevant(
    trackId: String,
    currentEntry: QueueEntry?,
    queue: List<QueueEntry>
): Boolean {
    if (currentEntry == null || queue.isEmpty()) return true
    if (currentEntry is QueueEntry.StreamingTrack && currentEntry.track.id == trackId) return true
    var currentIndex = queue.indexOfFirst { it === currentEntry }
    if (currentIndex < 0 && currentEntry is QueueEntry.StreamingTrack) {
        currentIndex = queue.indexOfFirst { it is QueueEntry.StreamingTrack && it.track.id == currentEntry.track.id }
    }
    if (currentIndex >= 0 && queue.size > 1) {
        val nextEntry = queue[(currentIndex + 1) % queue.size]
        if (nextEntry is QueueEntry.StreamingTrack && nextEntry.track.id == trackId) return true
    }
    return false
}

internal suspend fun <T> resolveWithSkipGuard(
    trackId: String,
    currentQueueEntryFlow: kotlinx.coroutines.flow.StateFlow<QueueEntry?>,
    queueFlow: kotlinx.coroutines.flow.StateFlow<List<QueueEntry>>,
    skipSettleDelay: Duration,
    isCached: suspend () -> Boolean,
    forceRefresh: Boolean = false,
    onStale: (String) -> Unit = {},
    block: suspend () -> T
): T {
    fun relevant(): Boolean = isTrackRelevant(trackId, currentQueueEntryFlow.value, queueFlow.value)

    if (!relevant()) {
        onStale("skipping stale track $trackId (no longer current/next)")
        throw StaleTrackException(trackId)
    }
    val needsDebounce = !forceRefresh && skipSettleDelay > Duration.ZERO && !isCached()
    if (needsDebounce) {
        delay(skipSettleDelay)
        if (!relevant()) {
            onStale("skipping stale track $trackId after $skipSettleDelay settle")
            throw StaleTrackException(trackId)
        }
    }
    return coroutineScope {
        val staleSignal = CompletableDeferred<Unit>()
        val work = async { block() }
        val watcher = launch {
            currentQueueEntryFlow.first { !relevant() }
            staleSignal.complete(Unit)
            work.cancel(CancellationException("Track $trackId is no longer current/next"))
        }
        try {
            work.await()
        } catch (e: CancellationException) {
            if (staleSignal.isCompleted) {
                onStale("cancelled in-flight resolve for stale track $trackId")
                throw StaleTrackException(trackId)
            }
            throw e
        } finally {
            watcher.cancel()
        }
    }
}

internal class StreamProxy(
    private val httpClient: HttpClient,
    private val streamingUrlRepository: StreamingUrlRepository,
    private val cacheManager: CacheManager,
    private val audioPlayerQueue: AudioPlayerQueue,
    private val isCachingEnabled: () -> Boolean,
    private val activePort: () -> Int?,
    private val scope: CoroutineScope,
    private val skipSettleDelay: Duration = DEFAULT_SKIP_SETTLE_DELAY): KoinComponent {
    val logger by injectLogger<StreamProxy>()

    companion object {
        private const val HOST = "127.0.0.1"
        private val CLIENT_CLOSED_REQUEST = HttpStatusCode(499, "Client Closed Request")
        internal val DEFAULT_SKIP_SETTLE_DELAY: Duration = 200.milliseconds
        private const val MAX_CHUNK_RETRIES = 2
        private const val STREAM_BUFFER_BYTES = 64 * 1024
    }

    private fun isTrackRelevant(trackId: String): Boolean = isTrackRelevant(
        trackId = trackId,
        currentEntry = audioPlayerQueue.currentQueueEntryFlow.value,
        queue = audioPlayerQueue.queueFlow.value
    )

    private suspend fun resolveRelevantStreamInfo(
        trackId: String,
        forceRefresh: Boolean = false
    ): StreamInfo? = resolveWithSkipGuard(
        trackId = trackId,
        currentQueueEntryFlow = audioPlayerQueue.currentQueueEntryFlow,
        queueFlow = audioPlayerQueue.queueFlow,
        skipSettleDelay = skipSettleDelay,
        isCached = { streamingUrlRepository.hasValidCachedStreamUrl(trackId) },
        forceRefresh = forceRefresh,
        onStale = { message -> logger.i { "[Req] $message" } }
    ) {
        streamingUrlRepository.resolveStreamInfo(trackId, forceRefresh = forceRefresh)
    }

    private val fileSystem = FileSystem.SYSTEM
    private val streamingInProgress = mutableSetOf<String>()

    /** Tracks whose response is being written to the music cache right now: one writer per track. */
    private val cacheWriters = mutableSetOf<String>()
    private val streamingMutex = Mutex()

    private fun getTrackMetadata(trackId: String): MetadataTrack? {
        return audioPlayerQueue.queueFlow.value
            .filterIsInstance<QueueEntry.StreamingTrack>()
            .firstOrNull { it.track.id == trackId }
            ?.track
    }

    suspend fun handleStreamRequest(call: ApplicationCall, requestMethod: HttpMethod) {
        val trackId = call.parameters["trackId"]?.trim().orEmpty()
        if (trackId.isBlank()) {
            logger.w { "Rejecting /stream request with missing track id" }
            call.respond(HttpStatusCode.BadRequest, "Missing track id")
            return
        }

        logger.i {
            "[Req] $requestMethod /stream/$trackId from=${call.request.local.remoteHost} " +
                "version=${call.request.local.version} range=${call.request.headers[HttpHeaders.Range]} " +
                "ua=${call.request.headers[HttpHeaders.UserAgent]} " +
                "connection=${call.request.headers[HttpHeaders.Connection]} caching=${isCachingEnabled()}"
        }

        if (isCachingEnabled()) {
            val cachedEntry = cacheManager.findCachedEntry(trackId)
            if (cachedEntry != null) {
                val (filePath, entry) = cachedEntry
                logger.d { "Serving track $trackId from cache" }
                when (requestMethod) {
                    HttpMethod.Head -> cacheManager.serveCacheHead(call, entry)
                    HttpMethod.Get -> cacheManager.serveCacheGet(call, filePath, entry)
                    else -> call.respond(HttpStatusCode.MethodNotAllowed)
                }
                return
            }

            // HEAD requests and partial/probe ranges (e.g. AVPlayer `bytes=0-1`) never produce a
            // cached file, so they must neither claim streamingInProgress nor block waiting for one.
            val startsAtZero = requestMethod == HttpMethod.Get &&
                (call.request.headers[HttpHeaders.Range]?.let { wholeFileRangeRequest(it) } ?: true)
            val isFirstRequest = if (startsAtZero) {
                streamingMutex.withLock {
                    if (trackId in streamingInProgress) {
                        false
                    } else {
                        streamingInProgress.add(trackId)
                        true
                    }
                }
            } else {
                false
            }

            if (startsAtZero && !isFirstRequest) {
                logger.d { "Track $trackId is being cached, waiting for cache" }
                var waited = 0
                while (waited < 5) {
                    delay(150.milliseconds)
                    waited++
                    if (!isTrackRelevant(trackId)) {
                        logger.i { "[Req] aborting cache wait for stale track $trackId" }
                        call.respond(CLIENT_CLOSED_REQUEST, "Track skipped")
                        return
                    }
                    val entry = cacheManager.findCachedEntry(trackId)
                    if (entry != null) {
                        val (filePath, e) = entry
                        logger.d { "Track $trackId became available from cache" }
                        when (requestMethod) {
                            HttpMethod.Head -> cacheManager.serveCacheHead(call, e)
                            HttpMethod.Get -> cacheManager.serveCacheGet(call, filePath, e)
                            else -> call.respond(HttpStatusCode.MethodNotAllowed)
                        }
                        return
                    }
                    // The caching request ended without committing (player disconnected or the
                    // source was switched); nothing left to wait for.
                    if (streamingMutex.withLock { trackId !in streamingInProgress }) break
                }
                logger.d { "No cache for track $trackId after waiting, falling through to upstream" }
            }

            try {
                doStreamFromUpstream(call, trackId, requestMethod)
            } finally {
                if (isFirstRequest) {
                    withContext(NonCancellable) {
                        streamingMutex.withLock { streamingInProgress.remove(trackId) }
                    }
                }
            }
            return
        }

        doStreamFromUpstream(call, trackId, requestMethod)
    }

    private suspend fun doStreamFromUpstream(call: ApplicationCall, trackId: String, requestMethod: HttpMethod) {
        val resolveStart = TimeSource.Monotonic.markNow()
        val streamInfo = try {
            resolveRelevantStreamInfo(trackId)
        } catch (_: StaleTrackException) {
            call.respond(CLIENT_CLOSED_REQUEST, "Track skipped")
            return
        }
        logger.i {
            "[Req] resolved stream for $trackId in ${resolveStart.elapsedNow()}: " +
                "protocol=${streamInfo?.protocol} codec=${streamInfo?.codec} container=${streamInfo?.container} " +
                "url=${streamInfo?.url?.take(120)}"
        }
        if (streamInfo == null) {
            logger.w { "Unable to resolve stream for track $trackId" }
            call.respond(HttpStatusCode.NotFound, "Unable to resolve stream for track $trackId")
            return
        }

        if (streamInfo.protocol != StreamProtocol.PROGRESSIVE) {
            val port = activePort() ?: 8080
            val manifestUrl = "http://$HOST:$port/manifest/${trackId}"
            logger.d { "Redirecting $trackId to manifest URL: $manifestUrl" }
            call.response.headers.append(HttpHeaders.Location, manifestUrl)
            call.respond(HttpStatusCode.Found)
            return
        }

        proxyStream(call, streamInfo.url, trackId, requestMethod)
    }

    suspend fun handleManifestRequest(call: ApplicationCall) {
        val trackId = call.parameters["trackId"]?.trim().orEmpty()
        if (trackId.isBlank()) {
            logger.w { "Rejecting /manifest request with missing track id" }
            call.respond(HttpStatusCode.BadRequest, "Missing track id")
            return
        }

        val streamInfo = try {
            resolveRelevantStreamInfo(trackId)
        } catch (_: StaleTrackException) {
            call.respond(CLIENT_CLOSED_REQUEST, "Track skipped")
            return
        }
        if (streamInfo == null) {
            logger.w { "Unable to resolve stream for track $trackId" }
            call.respond(HttpStatusCode.NotFound, "Unable to resolve stream for track $trackId")
            return
        }

        if (streamInfo.protocol == StreamProtocol.PROGRESSIVE) {
            logger.w { "Track $trackId is not a manifest stream" }
            call.respond(HttpStatusCode.BadRequest, "Not a manifest stream")
            return
        }

        proxyManifest(call, streamInfo.url, trackId, streamInfo.protocol)
    }

    suspend fun handleSegmentRequest(call: ApplicationCall) {
        val trackId = call.parameters["trackId"]?.trim().orEmpty()
        val segmentUrl = call.parameters["url"]?.let { decodeUrl(it) }

        if (trackId.isBlank() || segmentUrl.isNullOrBlank()) {
            logger.w { "Rejecting /segment request with missing parameters" }
            call.respond(HttpStatusCode.BadRequest, "Missing track id or segment url")
            return
        }

        proxySegment(call, segmentUrl, trackId)
    }

    private suspend fun proxyManifest(
        call: ApplicationCall,
        manifestUrl: String,
        trackId: String,
        protocol: StreamProtocol
    ) {
        var currentUrl = manifestUrl
        var currentProtocol = protocol
        var attemptedRefresh = false
        while (true) {
            logger.d { "Proxying manifest for track $trackId ($currentProtocol): $currentUrl" }
            val response = runCatching {
                httpClient.request(currentUrl) {
                    method = HttpMethod.Get
                    call.forwardRequestHeaderIfPresent(headers, HttpHeaders.Accept)
                    call.forwardRequestHeaderIfPresent(headers, HttpHeaders.UserAgent)
                }
            }.getOrElse { throwable ->
                if (throwable is CancellationException) throw throwable
                logger.w(throwable) { "Failed to fetch manifest for track $trackId" }
                call.respond(HttpStatusCode.BadGateway, "Failed to fetch manifest")
                return
            }

            if (response.status.value >= 400) {
                logger.w { "Manifest request failed for track $trackId with status ${response.status.value}" }
                if (response.status.value in REFRESHABLE_HTTP_STATUSES) {
                    streamingUrlRepository.invalidateCachedStreamUrl(trackId, currentUrl)
                    if (!attemptedRefresh) {
                        attemptedRefresh = true
                        val refreshed = try {
                            resolveRelevantStreamInfo(trackId, forceRefresh = true)
                        } catch (_: StaleTrackException) {
                            call.respond(CLIENT_CLOSED_REQUEST, "Track skipped")
                            return
                        }
                        if (refreshed != null && refreshed.url.isNotBlank() && refreshed.url != currentUrl) {
                            if (refreshed.protocol == StreamProtocol.PROGRESSIVE) {
                                proxyStream(call, refreshed.url, trackId, HttpMethod.Get)
                                return
                            }
                            currentUrl = refreshed.url
                            currentProtocol = refreshed.protocol
                            continue
                        }
                    }
                }
                call.respond(HttpStatusCode.BadGateway, "Failed to fetch manifest")
                return
            }

            val manifestText = response.bodyAsText()
            val port = activePort() ?: 8080
            val serverUrl = "http://$HOST:$port"
            val rewrittenManifest = when (currentProtocol) {
                StreamProtocol.HLS -> rewriteHlsManifest(manifestText, currentUrl, serverUrl, trackId)
                StreamProtocol.DASH -> rewriteDashManifest(manifestText, currentUrl, serverUrl, trackId)
                else -> manifestText
            }

            val contentType = when (currentProtocol) {
                StreamProtocol.HLS -> ContentType("application", "vnd.apple.mpegurl")
                StreamProtocol.DASH -> ContentType("application", "dash+xml")
                else -> ContentType.Application.OctetStream
            }

            call.respond(object : OutgoingContent.WriteChannelContent() {
                override val status: HttpStatusCode = HttpStatusCode.OK
                override val contentType: ContentType = contentType
                override val contentLength: Long = rewrittenManifest.encodeToByteArray().size.toLong()

                override suspend fun writeTo(channel: io.ktor.utils.io.ByteWriteChannel) {
                    channel.writeFully(rewrittenManifest.encodeToByteArray())
                }
            })
            return
        }
    }

    private suspend fun proxySegment(
        call: ApplicationCall,
        segmentUrl: String,
        trackId: String
    ) {
        logger.d { "Proxying segment for track $trackId" }

        runCatching {
            httpClient.prepareRequest(segmentUrl) {
                method = HttpMethod.Get
                call.forwardRequestHeaderIfPresent(headers, HttpHeaders.Range)
                call.forwardRequestHeaderIfPresent(headers, HttpHeaders.Accept)
                call.forwardRequestHeaderIfPresent(headers, HttpHeaders.UserAgent)
            }.execute { response -> respondWithSegment(call, response, trackId) }
        }.onFailure { throwable ->
            if (throwable is CancellationException) throw throwable
            if (throwable.isClientDisconnect()) {
                logger.d { "Player closed the connection while streaming segment of track $trackId" }
                return
            }
            logger.w(throwable) { "Failed to fetch segment for track $trackId" }
            runCatching { call.respond(HttpStatusCode.BadGateway, "Failed to fetch segment") }
        }
    }

    private suspend fun respondWithSegment(call: ApplicationCall, response: HttpResponse, trackId: String) {

        if (response.status.value >= 400) {
            logger.w { "Segment request failed for track $trackId with status ${response.status.value}" }
            if (response.status.value in setOf(403, 404, 410)) {
                streamingUrlRepository.invalidateCachedStreamUrl(trackId)
            }
            call.respond(HttpStatusCode.BadGateway, "Failed to fetch segment")
            return
        }

        val downstreamHeaders = upstreamHeadersToForward(response)
        val downstreamContentLength = downstreamHeaders[HttpHeaders.ContentLength]?.toLongOrNull()

        call.respond(object : OutgoingContent.WriteChannelContent() {
            override val status: HttpStatusCode = response.status
            override val headers: Headers = downstreamHeaders.passthroughForPlayer()
            override val contentLength: Long? = downstreamContentLength
            override val contentType: ContentType? =
                downstreamHeaders[HttpHeaders.ContentType]?.let { raw ->
                    runCatching { ContentType.parse(raw) }.getOrNull()
                }

            override suspend fun writeTo(channel: io.ktor.utils.io.ByteWriteChannel) {
                response.bodyAsChannel().copyTo(channel)
            }
        })
    }

    private suspend fun proxyStream(
        call: ApplicationCall,
        streamUrl: String,
        trackId: String,
        requestMethod: HttpMethod
    ) {
        logger.d { "Proxying stream for track $trackId using $requestMethod" }

        var currentUrl = streamUrl
        var attemptedRefresh = false
        val upstreamStart = TimeSource.Monotonic.markNow()
        val clientRangeHeader = call.request.headers[HttpHeaders.Range]
        val openEndedStart = if (requestMethod == HttpMethod.Get) parseOpenEndedRangeStart(clientRangeHeader) else null

        // `request()` buffers the whole body before returning, which stalls the player until
        // the full track is downloaded. `execute {}` hands over the response as soon as headers
        // arrive so the body can be streamed. For open-ended GETs, request a small first range
        // chunk (256 KB) then 1 MB chunks so CDNs like googlevideo.com don't throttle whole-file
        // connections and transient mid-song drops can retry from the exact byte offset.
        while (true) {
            var pendingRetryStatus: Int? = null
            var retryAfterSec: Long = 1L
            var responded = false
            val requestedChunkRange = openEndedStart?.let { start ->
                "bytes=$start-${start + FIRST_CHUNK_BYTES - 1L}"
            }
            val failure = runCatching {
                httpClient.prepareRequest(currentUrl) {
                    method = requestMethod
                    if (requestedChunkRange != null) {
                        headers.append(HttpHeaders.Range, requestedChunkRange)
                        headers.append(HttpHeaders.AcceptEncoding, "identity")
                    } else {
                        call.forwardRequestHeaderIfPresent(headers, HttpHeaders.Range)
                        call.forwardRequestHeaderIfPresent(headers, HttpHeaders.IfRange)
                    }
                    call.forwardRequestHeaderIfPresent(headers, HttpHeaders.Accept)
                    call.forwardRequestHeaderIfPresent(headers, HttpHeaders.UserAgent)
                }.execute { response ->
                    logger.i {
                        "[Req] upstream headers for $trackId after ${upstreamStart.elapsedNow()}: " +
                            "status=${response.status} version=${response.version} chunk=$requestedChunkRange " +
                            "headers=${response.headers.entries().joinToString { "${it.key}=${it.value}" }}"
                    }
                    if (response.status.value < 400) {
                        val contentRange = if (openEndedStart != null && response.status == HttpStatusCode.PartialContent) {
                            parseContentRangeInfo(response.headers[HttpHeaders.ContentRange])
                                ?.takeIf { it.start == openEndedStart }
                        } else {
                            null
                        }
                        if (openEndedStart != null && contentRange != null) {
                            respondChunkedStream(
                                call = call,
                                initialResponse = response,
                                initialRange = contentRange,
                                initialUrl = currentUrl,
                                trackId = trackId,
                                clientSentRange = clientRangeHeader != null
                            )
                        } else {
                            respondWithUpstream(call, response, trackId, requestMethod)
                        }
                        responded = true
                        return@execute
                    }

                    logger.w { "Upstream stream request failed for track $trackId with status ${response.status.value}" }
                    if (response.status.value in REFRESHABLE_HTTP_STATUSES && !attemptedRefresh) {
                        pendingRetryStatus = response.status.value
                        retryAfterSec = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull() ?: 1L
                        return@execute
                    }

                    if (response.status.value in REFRESHABLE_HTTP_STATUSES) {
                        streamingUrlRepository.invalidateCachedStreamUrl(trackId, currentUrl)
                    }
                    respondWithUpstream(call, response, trackId, requestMethod)
                    responded = true
                }
            }.exceptionOrNull()

            if (failure != null) {
                if (failure is CancellationException) throw failure
                if (failure is StaleTrackException) {
                    runCatching { call.respond(CLIENT_CLOSED_REQUEST, "Track skipped") }
                    return
                }
                if (failure.isClientDisconnect()) {
                    // Expected (skips, seeks, crossfade tails): no stack trace.
                    logger.d { "[Req] player closed the connection while streaming track $trackId" }
                    return
                }
                logger.w(failure) { "Failed to fetch upstream stream for track $trackId" }
                // Throws if the response already started streaming; nothing more to send then
                runCatching { call.respond(HttpStatusCode.BadGateway, "Failed to fetch upstream stream") }
                return
            }

            if (responded) return
            val statusToRetry = pendingRetryStatus ?: return

            // Upstream socket is already released here before sleeping or running NewPipe refresh.
            streamingUrlRepository.invalidateCachedStreamUrl(trackId, currentUrl)
            attemptedRefresh = true
            if (statusToRetry == 429) {
                delay(retryAfterSec.coerceIn(1L, 5L).seconds)
            }
            val refreshed = try {
                resolveRelevantStreamInfo(trackId, forceRefresh = true)
            } catch (_: StaleTrackException) {
                runCatching { call.respond(CLIENT_CLOSED_REQUEST, "Track skipped") }
                return
            }
            if (refreshed == null || refreshed.url.isBlank() || refreshed.url == currentUrl) {
                val cachedEntry = if (isCachingEnabled()) cacheManager.findCachedEntry(trackId) else null
                if (cachedEntry != null) {
                    val (filePath, entry) = cachedEntry
                    if (requestMethod == HttpMethod.Get) cacheManager.serveCacheGet(call, filePath, entry)
                    else cacheManager.serveCacheHead(call, entry)
                } else {
                    runCatching {
                        call.respond(HttpStatusCode.fromValue(statusToRetry), "Upstream stream unavailable")
                    }
                }
                return
            }
            if (refreshed.protocol != StreamProtocol.PROGRESSIVE) {
                val port = activePort() ?: 8080
                val manifestUrl = "http://$HOST:$port/manifest/$trackId"
                call.response.headers.append(HttpHeaders.Location, manifestUrl)
                call.respond(HttpStatusCode.Found)
                return
            }
            logger.d { "Retrying stream for track $trackId using refreshed URL" }
            currentUrl = refreshed.url
        }
    }

    private inner class StreamCacheSession(
        private val trackId: String,
        private val cacheFilename: String,
        private val cacheContentType: String,
        private val expectedLength: Long?,
        private val releaseWriter: suspend () -> Unit,
    ) {
        private var cacheDir: okio.Path? = null
        private var cacheFile: okio.Path? = null
        private var cacheSink: okio.BufferedSink? = null
        private var cacheWritable = false
        private var streamComplete = false
        private var totalBytes = 0L

        fun open() {
            val dirAndFile = runCatching {
                val dir = cacheManager.resolveCacheDir()
                fileSystem.createDirectories(dir)
                // Written beside the final name and moved there once complete, so a cut-off download
                // never replaces or truncates a cached file.
                dir to (dir / "$cacheFilename.part".toPath())
            }.onFailure { error ->
                logger.w(error) { "Audio cache is unavailable; streaming without caching track $trackId" }
            }.getOrNull() ?: return
            cacheDir = dirAndFile.first
            cacheFile = dirAndFile.second
            cacheSink = runCatching { fileSystem.sink(dirAndFile.second).buffer() }
                .onFailure { error ->
                    logger.w(error) { "Could not open audio cache; streaming without caching track $trackId" }
                }
                .getOrNull()
            cacheWritable = cacheSink != null
        }

        fun record(buffer: ByteArray, length: Int) {
            if (cacheWritable) {
                try {
                    cacheSink!!.write(buffer, 0, length)
                } catch (error: Exception) {
                    cacheWritable = false
                    logger.w(error) { "Audio cache write failed; continuing playback for track $trackId" }
                }
            }
            totalBytes += length
        }

        fun markComplete() {
            streamComplete = true
        }

        suspend fun close() {
            try {
                cacheSink?.close()
            } catch (error: Exception) {
                cacheWritable = false
                logger.w(error) { "Audio cache close failed for track $trackId" }
            }

            var cacheCommitted = false
            val partFile = cacheFile
            val dir = cacheDir
            if (streamComplete && cacheWritable && partFile != null && dir != null && totalBytes > 0L &&
                (expectedLength == null || expectedLength == totalBytes)
            ) {
                withContext(NonCancellable) {
                    try {
                        fileSystem.atomicMove(partFile, dir / cacheFilename.toPath())
                        cacheManager.commitCacheEntry(
                            trackId = trackId,
                            filename = cacheFilename,
                            sizeBytes = totalBytes,
                            contentType = cacheContentType
                        )
                        cacheCommitted = true
                        scope.launch {
                            runCatching { cacheManager.evictIfNeeded() }
                                .onFailure { error -> logger.w(error) { "Audio cache eviction failed" } }
                        }
                    } catch (error: Exception) {
                        logger.w(error) { "Could not index cached audio for track $trackId" }
                    }
                }
            }

            // Cache storage is optional: discard partial/unindexed files without failing playback.
            if (!cacheCommitted && partFile != null) {
                runCatching {
                    if (fileSystem.exists(partFile)) fileSystem.delete(partFile)
                }.onFailure { error -> logger.w(error) { "Could not remove partial cache for track $trackId" } }
            }
            releaseWriter()
        }
    }

    private suspend fun openCacheSession(
        trackId: String,
        wantsCache: Boolean,
        contentType: String?,
        expectedLength: Long?,
    ): Pair<StreamCacheSession?, suspend () -> Unit> {
        val cacheTrack = if (wantsCache) getTrackMetadata(trackId) else null
        // Two responses writing one file corrupt it (a prefetch and the player's own request can
        // overlap): only the first writes, the other just streams.
        val doCache = cacheTrack != null && streamingMutex.withLock { cacheWriters.add(trackId) }
        if (cacheTrack != null && !doCache) {
            logger.d { "Track $trackId is already being cached; streaming without caching" }
        }
        val cacheFilename = if (doCache && cacheTrack != null) {
            cacheManager.resolveCacheFilename(cacheTrack, contentType)
        } else {
            null
        }
        // Released by whichever finally runs first, and only once: a second release could drop
        // the claim of another request that took over the track in between.
        var writerReleased = false
        val releaseWriter: suspend () -> Unit = {
            if (doCache) withContext(NonCancellable) {
                streamingMutex.withLock {
                    if (!writerReleased) {
                        writerReleased = true
                        cacheWriters.remove(trackId)
                    }
                }
            }
        }
        val session = cacheFilename?.let {
            StreamCacheSession(
                trackId = trackId,
                cacheFilename = it,
                cacheContentType = contentType ?: "application/octet-stream",
                expectedLength = expectedLength,
                releaseWriter = releaseWriter
            )
        }
        return session to releaseWriter
    }

    private suspend fun respondChunkedStream(
        call: ApplicationCall,
        initialResponse: HttpResponse,
        initialRange: ContentRangeInfo,
        initialUrl: String,
        trackId: String,
        clientSentRange: Boolean
    ) {
        val requestedStart = initialRange.start
        val totalSize = initialRange.total
        val responseLength = totalSize - requestedStart
        val upstreamHeaders = upstreamHeadersToForward(initialResponse)
        val rawContentType = upstreamHeaders[HttpHeaders.ContentType]
        val parsedContentType = rawContentType?.let { runCatching { ContentType.parse(it) }.getOrNull() }
        val downstreamHeaders = HeadersBuilder().apply {
            upstreamHeaders.getAll(HttpHeaders.ETag)?.forEach { append(HttpHeaders.ETag, it) }
            upstreamHeaders.getAll(HttpHeaders.LastModified)?.forEach { append(HttpHeaders.LastModified, it) }
            append(HttpHeaders.AcceptRanges, "bytes")
            if (clientSentRange) {
                append(HttpHeaders.ContentRange, "bytes $requestedStart-${totalSize - 1L}/$totalSize")
            }
        }.build()

        val wantsCache = requestedStart == 0L && isCachingEnabled()
        val (cacheSession, releaseWriter) = openCacheSession(
            trackId = trackId,
            wantsCache = wantsCache,
            contentType = rawContentType,
            expectedLength = totalSize
        )

        try {
            call.respond(object : OutgoingContent.WriteChannelContent() {
                override val status: HttpStatusCode =
                    if (clientSentRange) HttpStatusCode.PartialContent else HttpStatusCode.OK
                override val headers: Headers = downstreamHeaders
                override val contentLength: Long = responseLength
                override val contentType: ContentType? = parsedContentType

                override suspend fun writeTo(channel: io.ktor.utils.io.ByteWriteChannel) {
                    val writeStart = TimeSource.Monotonic.markNow()
                    logger.i {
                        "[Req] start chunked write for $trackId start=$requestedStart total=$totalSize " +
                            "firstChunk=${initialRange.end - initialRange.start + 1L} cache=${cacheSession != null}"
                    }
                    cacheSession?.open()
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    var cursor = requestedStart
                    var activeUrl = initialUrl
                    var refreshedMidStream = false
                    try {
                        // Drain chunk 0 from the already-open response without an extra round trip.
                        drainChunk(initialResponse, channel, buffer, cacheSession) { read -> cursor += read }
                        if (cursor != initialRange.end + 1L) {
                            throw IOException("Initial chunk ended early at $cursor (expected ${initialRange.end + 1L})")
                        }

                        while (cursor < totalSize) {
                            val chunkEnd = nextChunkEnd(cursor, totalSize, isFirstChunk = false)
                            var chunkRetries = 0
                            while (cursor <= chunkEnd) {
                                if (!isTrackRelevant(trackId)) {
                                    throw StaleTrackException(trackId)
                                }
                                var pendingError: Throwable? = null
                                var pendingRefreshStatus: Int? = null
                                var retryAfterSec = 1L
                                val attemptStartCursor = cursor
                                val rangeValue = "bytes=$cursor-$chunkEnd"
                                val chunkFailure = runCatching {
                                    httpClient.prepareRequest(activeUrl) {
                                        method = HttpMethod.Get
                                        headers.append(HttpHeaders.Range, rangeValue)
                                        headers.append(HttpHeaders.AcceptEncoding, "identity")
                                        call.forwardRequestHeaderIfPresent(headers, HttpHeaders.Accept)
                                        call.forwardRequestHeaderIfPresent(headers, HttpHeaders.UserAgent)
                                    }.execute { chunkResponse ->
                                        if (chunkResponse.status.value in REFRESHABLE_HTTP_STATUSES) {
                                            pendingRefreshStatus = chunkResponse.status.value
                                            retryAfterSec = chunkResponse.headers[HttpHeaders.RetryAfter]?.toLongOrNull() ?: 1L
                                            return@execute
                                        }
                                        if (chunkResponse.status != HttpStatusCode.PartialContent) {
                                            throw IOException("Unexpected status ${chunkResponse.status.value} for $rangeValue")
                                        }
                                        val rangeInfo = parseContentRangeInfo(chunkResponse.headers[HttpHeaders.ContentRange])
                                        if (rangeInfo == null || rangeInfo.start != cursor || rangeInfo.total != totalSize) {
                                            throw IOException("Mismatched Content-Range '${chunkResponse.headers[HttpHeaders.ContentRange]}' for $rangeValue")
                                        }
                                        // Advance cursor per write so a mid-chunk read error never
                                        // duplicates bytes already flushed to the player or cache.
                                        drainChunk(chunkResponse, channel, buffer, cacheSession) { read -> cursor += read }
                                        if (cursor == attemptStartCursor) {
                                            throw IOException("Empty chunk body for $rangeValue")
                                        }
                                    }
                                }.exceptionOrNull()

                                if (chunkFailure != null) {
                                    // Inside chunked reads, only actual player-write errors (never upstream
                                    // ClosedByteChannelException resets) mean the player disconnected.
                                    if (chunkFailure is CancellationException ||
                                        chunkFailure is ClientDisconnectException ||
                                        chunkFailure is StaleTrackException
                                    ) {
                                        throw chunkFailure
                                    }
                                    pendingError = chunkFailure
                                } else if (pendingRefreshStatus == null && cursor <= chunkEnd) {
                                    // Guard against a server closing a chunk early without an error
                                    // so retries stay bounded instead of looping forever.
                                    pendingError = IOException("Chunk $rangeValue ended early at $cursor")
                                }

                                if (pendingRefreshStatus != null) {
                                    val status = pendingRefreshStatus!!
                                    streamingUrlRepository.invalidateCachedStreamUrl(trackId, activeUrl)
                                    if (!refreshedMidStream) {
                                        refreshedMidStream = true
                                        if (status == 429) {
                                            delay(retryAfterSec.coerceIn(1L, 5L).seconds)
                                        }
                                        val refreshed = resolveRelevantStreamInfo(trackId, forceRefresh = true)
                                        if (refreshed != null && refreshed.url.isNotBlank() &&
                                            refreshed.protocol == StreamProtocol.PROGRESSIVE &&
                                            refreshed.url != activeUrl
                                        ) {
                                            logger.d { "[Req] refreshed URL mid-stream for $trackId at byte $cursor" }
                                            activeUrl = refreshed.url
                                            continue
                                        }
                                    }
                                    throw IOException("Chunk $rangeValue failed with status $status")
                                }

                                if (pendingError != null) {
                                    if (chunkRetries >= MAX_CHUNK_RETRIES) {
                                        throw pendingError
                                    }
                                    chunkRetries++
                                    logger.w(pendingError) {
                                        "[Req] retrying chunk at byte $cursor for $trackId ($chunkRetries/$MAX_CHUNK_RETRIES)"
                                    }
                                    delay((250L * chunkRetries).milliseconds)
                                    continue
                                }
                            }
                        }

                        cacheSession?.markComplete()
                        logger.i { "[Req] finished chunked write for $trackId (${cursor - requestedStart} B) in ${writeStart.elapsedNow()}" }
                    } catch (e: Throwable) {
                        if (e.isClientDisconnect() || e is StaleTrackException) {
                            logger.d { "[Req] chunked write for $trackId stopped at byte $cursor after ${writeStart.elapsedNow()}" }
                        } else {
                            logger.i(e) { "[Req] chunked write for $trackId aborted at byte $cursor after ${writeStart.elapsedNow()}: ${e::class.simpleName}: ${e.message}" }
                        }
                        throw e
                    } finally {
                        if (cacheSession != null) {
                            cacheSession.close()
                        } else {
                            releaseWriter()
                        }
                    }
                }
            })
        } finally {
            releaseWriter()
        }
    }

    private class ClientDisconnectException(cause: Throwable) : IOException("Player closed connection", cause)

    private suspend fun drainChunk(
        response: HttpResponse,
        channel: io.ktor.utils.io.ByteWriteChannel,
        buffer: ByteArray,
        cacheSession: StreamCacheSession?,
        onBytesWritten: (Int) -> Unit = {}
    ): Long {
        val source = response.bodyAsChannel()
        var written = 0L
        while (true) {
            val read = source.readAvailable(buffer, 0, buffer.size)
            if (read < 0) break
            if (read == 0) continue
            try {
                channel.writeFully(buffer, 0, read)
                channel.flush()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                throw ClientDisconnectException(e)
            }
            cacheSession?.record(buffer, read)
            onBytesWritten(read)
            written += read
        }
        return written
    }

    private suspend fun respondWithUpstream(
        call: ApplicationCall,
        upstream: HttpResponse,
        trackId: String,
        requestMethod: HttpMethod
    ) {
        if (upstream.status.value >= 400 && isCachingEnabled()) {
            val cachedEntry = cacheManager.findCachedEntry(trackId)
            if (cachedEntry != null) {
                val (filePath, entry) = cachedEntry
                logger.d { "Falling back to cache for track $trackId after upstream error" }
                if (requestMethod == HttpMethod.Get) {
                    cacheManager.serveCacheGet(call, filePath, entry)
                } else {
                    cacheManager.serveCacheHead(call, entry)
                }
                return
            }
        }

        val downstreamHeaders = upstreamHeadersToForward(upstream)
        val downstreamContentLength = downstreamHeaders[HttpHeaders.ContentLength]?.toLongOrNull()
        logger.v {
            "Proxy response headers for $trackId status=${upstream.status.value} " +
                    "contentType=${downstreamHeaders[HttpHeaders.ContentType]} " +
                    "contentLength=${downstreamHeaders[HttpHeaders.ContentLength]} " +
                    "contentRange=${downstreamHeaders[HttpHeaders.ContentRange]} " +
                    "acceptRanges=${downstreamHeaders[HttpHeaders.AcceptRanges]}"
        }

        if (requestMethod == HttpMethod.Head) {
            call.respond(object : OutgoingContent.NoContent() {
                override val status: HttpStatusCode = upstream.status
                override val headers: Headers = downstreamHeaders.passthroughForPlayer()
                override val contentLength: Long? = downstreamContentLength
            })
            return
        }

        // Only the whole track can be cached: a 200, or a 206 that covers every byte (players ask for
        // `Range: bytes=0-`, and YouTube answers that with a 206). Other partial responses are never stored.
        val wholeFileRangeTotal = if (upstream.status == HttpStatusCode.PartialContent) {
            wholeFileRangeTotal(downstreamHeaders[HttpHeaders.ContentRange])
        } else {
            null
        }
        val wantsCache = requestMethod == HttpMethod.Get && isCachingEnabled() &&
                (upstream.status == HttpStatusCode.OK || wholeFileRangeTotal != null)
        val expectedLength = downstreamContentLength ?: wholeFileRangeTotal
        val (cacheSession, releaseWriter) = openCacheSession(
            trackId = trackId,
            wantsCache = wantsCache,
            contentType = downstreamHeaders[HttpHeaders.ContentType],
            expectedLength = expectedLength
        )

        try {
            call.respond(object : OutgoingContent.WriteChannelContent() {
                override val status: HttpStatusCode = upstream.status
                override val headers: Headers = downstreamHeaders.passthroughForPlayer()
                override val contentLength: Long? = downstreamContentLength
                override val contentType: ContentType? =
                    downstreamHeaders[HttpHeaders.ContentType]?.let { raw ->
                        runCatching { ContentType.parse(raw) }.getOrNull()
                    }

                override suspend fun writeTo(channel: io.ktor.utils.io.ByteWriteChannel) {
                    val writeStart = TimeSource.Monotonic.markNow()
                    logger.i { "[Req] start writing body for $trackId status=${upstream.status} cache=${cacheSession != null} expected=$expectedLength" }
                    try {
                        if (cacheSession == null) {
                            upstream.bodyAsChannel().copyTo(channel)
                        } else {
                            cacheSession.open()
                            val buffer = ByteArray(STREAM_BUFFER_BYTES)
                            drainChunk(upstream, channel, buffer, cacheSession)
                            cacheSession.markComplete()
                        }
                        logger.i { "[Req] finished writing body for $trackId in ${writeStart.elapsedNow()}" }
                    } catch (e: Throwable) {
                        if (e.isClientDisconnect()) {
                            logger.d { "[Req] body write for $trackId aborted after ${writeStart.elapsedNow()} (player closed connection)" }
                        } else {
                            logger.i(e) { "[Req] body write for $trackId aborted after ${writeStart.elapsedNow()}: ${e::class.simpleName}: ${e.message}" }
                        }
                        throw e
                    } finally {
                        if (cacheSession != null) {
                            cacheSession.close()
                        } else {
                            releaseWriter()
                        }
                    }
                }
            })
        } finally {
            releaseWriter()
        }
    }

    private fun resolveManifestUrl(rawUrl: String, baseUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val cleanBase = baseUrl.substringBefore('#').substringBefore('?')
        val origin = cleanBase.substringBefore("://") + "://" + cleanBase.substringAfter("://").substringBefore('/')
        return if (trimmed.startsWith("/")) {
            "$origin$trimmed"
        } else {
            val manifestBase = cleanBase.substringBeforeLast('/')
            "$manifestBase/$trimmed"
        }
    }

    private fun unescapeXmlEntities(raw: String): String =
        raw.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&")

    private fun escapeXmlAttrValue(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    private fun rewriteHlsManifest(
        manifest: String,
        baseUrl: String,
        serverUrl: String,
        trackId: String
    ): String {
        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        val lines = manifest.lines()
        val rewritten = lines.map { rawLine ->
            val line = rawLine.trim()
            when {
                line.isEmpty() -> rawLine
                line.startsWith("#") -> {
                    if (line.contains("URI=\"")) {
                        uriAttrRegex.replace(rawLine) { match ->
                            val absoluteUrl = resolveManifestUrl(match.groupValues[1], baseUrl)
                            val endpoint = if (absoluteUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                                "manifest"
                            } else {
                                "segment"
                            }
                            """URI="$serverUrl/$endpoint/$trackId?url=${encodeUrl(absoluteUrl)}""""
                        }
                    } else {
                        rawLine
                    }
                }
                else -> {
                    val absoluteUrl = resolveManifestUrl(line, baseUrl)
                    val endpoint = if (absoluteUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                        "manifest"
                    } else {
                        "segment"
                    }
                    "$serverUrl/$endpoint/$trackId?url=${encodeUrl(absoluteUrl)}"
                }
            }
        }
        return rewritten.joinToString("\n")
    }

    private fun rewriteDashManifest(
        manifest: String,
        baseUrl: String,
        serverUrl: String,
        trackId: String
    ): String {
        var rewritten = manifest

        val urlRegex = Regex("""(BaseURL|SegmentURL|Location)>([^<]+)""")
        rewritten = urlRegex.replace(rewritten) { match ->
            val tag = match.groupValues[1]
            val rawUrl = unescapeXmlEntities(match.groupValues[2])
            val absoluteUrl = resolveManifestUrl(rawUrl, baseUrl)
            val proxied = "$serverUrl/segment/$trackId?url=${encodeUrl(absoluteUrl)}"
            "$tag>${escapeXmlAttrValue(proxied)}"
        }

        val attrRegex = Regex("""\b(src|media|initialization|sourceURL)="([^"]+)"""")
        rewritten = attrRegex.replace(rewritten) { match ->
            val attr = match.groupValues[1]
            val rawUrl = unescapeXmlEntities(match.groupValues[2])
            val absoluteUrl = resolveManifestUrl(rawUrl, baseUrl)
            val proxied = "$serverUrl/segment/$trackId?url=${encodeUrl(absoluteUrl)}"
            """$attr="${escapeXmlAttrValue(proxied)}""""
        }

        return rewritten
    }

    /**
     * True when the failure came from writing to the player's socket (seek, skip or stop closes
     * it mid-stream), as opposed to a failure fetching from upstream.
     */
    private fun Throwable.isClientDisconnect(): Boolean =
        generateSequence(this) { it.cause }.take(10).any {
            it is ClientDisconnectException ||
                it is ChannelWriteException || it is ClosedWriteChannelException || it is ClosedByteChannelException ||
                (it is IOException && it.message?.contains("Broken pipe", ignoreCase = true) == true)
        }

    private fun encodeUrl(url: String): String = url.encodeURLParameter()
    private fun decodeUrl(encoded: String): String = encoded.decodeURLQueryComponent()

    private fun ApplicationCall.forwardRequestHeaderIfPresent(
        builder: HeadersBuilder,
        headerName: String
    ) {
        request.headers.getAll(headerName)?.forEach { value ->
            builder.append(headerName, value)
        }
    }

    private fun upstreamHeadersToForward(upstream: HttpResponse): Headers {
        return HeadersBuilder().apply {
            upstream.headers.forEach { name, values ->
                values.forEach { value -> append(name, value) }
            }
        }.build()
    }

}

private val REFRESHABLE_HTTP_STATUSES = setOf(403, 404, 410, 429)

private val PLAYER_PASSTHROUGH_HEADERS = listOf(
    HttpHeaders.ContentRange,
    HttpHeaders.AcceptRanges,
    HttpHeaders.ETag,
    HttpHeaders.LastModified,
)

/**
 * The upstream headers a player actually needs. Copying them all makes Ktor emit duplicate
 * Content-Length/Content-Type (also set through the OutgoingContent) and forwards hop-by-hop
 * headers like `Connection: keep-alive`, which VLC rejects by closing the socket right after
 * the response headers. Content-Range and Accept-Ranges must stay: without them the player
 * treats a 206 as invalid and the stream as unseekable, and e.g. WebM can't be demuxed.
 */
internal fun Headers.passthroughForPlayer(): Headers {
    val upstream = this
    return HeadersBuilder().apply {
        PLAYER_PASSTHROUGH_HEADERS.forEach { name ->
            upstream.getAll(name)?.forEach { value -> append(name, value) }
        }
    }.build()
}

internal const val FIRST_CHUNK_BYTES = 256L * 1024L
internal const val NEXT_CHUNK_BYTES = 1024L * 1024L

internal data class ContentRangeInfo(
    val start: Long,
    val end: Long,
    val total: Long
)

/** Parses `bytes <start>-<end>/<total>` when bounds are valid and complete. */
internal fun parseContentRangeInfo(contentRange: String?): ContentRangeInfo? {
    val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
        .matchEntire(contentRange?.trim() ?: return null) ?: return null
    val start = match.groupValues[1].toLongOrNull() ?: return null
    val end = match.groupValues[2].toLongOrNull() ?: return null
    val total = match.groupValues[3].toLongOrNull() ?: return null
    if (start < 0L || end < start || total <= end) return null
    return ContentRangeInfo(start, end, total)
}

/**
 * Start byte for chunked progressive streaming:
 * - No `Range` header → `0L`
 * - Open-ended `Range: bytes=<start>-` → `<start>`
 * - Bounded/suffix/multi-range (e.g. AVPlayer `bytes=0-1` probes) → `null` (forwarded untouched)
 */
internal fun parseOpenEndedRangeStart(rangeHeader: String?): Long? {
    if (rangeHeader.isNullOrBlank()) return 0L
    val match = Regex("""^bytes\s*=\s*(\d+)-\s*$""", RegexOption.IGNORE_CASE)
        .matchEntire(rangeHeader.trim()) ?: return null
    return match.groupValues[1].toLongOrNull()?.takeIf { it >= 0L }
}

/** Inclusive end byte for the next upstream chunk starting at [cursor]. */
internal fun nextChunkEnd(cursor: Long, totalSize: Long, isFirstChunk: Boolean): Long {
    val size = if (isFirstChunk) FIRST_CHUNK_BYTES else NEXT_CHUNK_BYTES
    return minOf(cursor + size - 1L, totalSize - 1L)
}

/**
 * The file size if [contentRange] covers the whole file (`bytes 0-(n-1)/n`, the answer to
 * `Range: bytes=0-`), else null: such a 206 carries the complete track and can be cached.
 */
internal fun wholeFileRangeTotal(contentRange: String?): Long? {
    val info = parseContentRangeInfo(contentRange) ?: return null
    return info.total.takeIf { info.start == 0L && info.end == it - 1L }
}

/**
 * Whether a `Range` request header asks for the whole file from byte 0 (`bytes=0-`).
 * Small probes like `bytes=0-1` or `bytes=0-0` (sent by AVPlayer) return false.
 */
internal fun wholeFileRangeRequest(range: String): Boolean =
    Regex("""^bytes\s*=\s*0-\s*$""", RegexOption.IGNORE_CASE).matches(range.trim())
