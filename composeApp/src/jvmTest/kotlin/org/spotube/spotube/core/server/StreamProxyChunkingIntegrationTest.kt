/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package org.spotube.spotube.core.server

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.writer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.SYSTEM
import okio.buffer
import okio.use
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioSource
import org.spotube.plugin_interfaces.plugin_apis.audio.AudioStream
import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.paths.Paths
import org.spotube.spotube.modules.settings.UserSettings
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration

class StreamProxyChunkingIntegrationTest {

    @BeforeTest
    fun setup() {
        startKoin {
            modules(module {
                factory { (tag: String?) -> Logger.withTag(tag ?: "test") }
            })
        }
    }

    @AfterTest
    fun teardown() {
        stopKoin()
    }

    private fun testTrack(id: String) = MetadataTrack(
        id = id,
        title = "Chunk Song",
        durationMs = 120_000,
        trackNumber = 1,
        discNumber = 1,
        artists = emptyList(),
        album = null,
        thumbnails = null,
        explicit = false,
        popularity = null,
        isrcCode = null,
        externalUri = null
    )

    private fun payloadBytes(size: Int): ByteArray = ByteArray(size) { i -> ((i * 31 + 17) and 0xFF).toByte() }

    private fun withProxy(
        upstream: MockEngine,
        trackId: String,
        streamUrls: List<String>,
        enableCaching: Boolean = true,
        block: suspend (baseUrl: String, cacheManager: CacheManager) -> Unit
    ) = runBlocking {
        val tmpDir = Files.createTempDirectory("kiwi-chunk-proxy-test").toFile()
        val proxyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val urlIndex = AtomicInteger(0)
        val settings = FakeUserSettingsSource(
            UserSettings(cacheFolder = tmpDir.absolutePath, enableMusicCaching = enableCaching)
        )
        val cacheManager = CacheManager(Paths(), settings)
        val queue = FakeStreamingAudioPlayerQueue()
        val track = testTrack(trackId)
        val entry = QueueEntry.StreamingTrack(track = track, protocol = StreamProtocol.PROGRESSIVE, url = "")
        queue.setQueue(listOf(entry))
        queue.setCurrent(entry)

        val pluginSource = FakeAudioPluginSource()
        val fakeAudioAPI = FakeAudioAPI().apply {
            onGetStreamsByTrack = {
                val idx = urlIndex.getAndIncrement().coerceAtMost(streamUrls.lastIndex)
                listOf(
                    AudioSource.Streamed(
                        id = "src-$idx",
                        title = track.title,
                        artist = null,
                        album = null,
                        thumbnails = emptyList(),
                        externalUri = null,
                        confidence = 1f,
                        streams = listOf(
                            AudioStream.Lossy(
                                url = streamUrls[idx],
                                codec = "opus",
                                container = "webm",
                                bitrate = 256_000,
                                protocol = StreamProtocol.PROGRESSIVE
                            )
                        )
                    )
                )
            }
            onGetStreamsOfAudioSource = { emptyList() }
        }
        pluginSource.setPlugin(FakeAudioPluginService("test-audio", fakeAudioAPI))
        val repo = StreamingUrlRepository(
            pluginManager = pluginSource,
            audioPlayerQueue = queue,
            matchedTracksRepository = FakeTrackSourceRepository(),
            settingsRepository = settings
        )
        val upstreamClient = HttpClient(upstream)
        var port = 0
        val proxy = StreamProxy(
            httpClient = upstreamClient,
            streamingUrlRepository = repo,
            cacheManager = cacheManager,
            audioPlayerQueue = queue,
            isCachingEnabled = { enableCaching },
            activePort = { port },
            scope = proxyScope,
            skipSettleDelay = Duration.ZERO
        )
        val server = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            routing {
                get("/stream/{trackId}") {
                    proxy.handleStreamRequest(call, HttpMethod.Get)
                }
            }
        }.start(wait = false)
        try {
            port = server.engine.resolvedConnectors().first().port
            block("http://127.0.0.1:$port", cacheManager)
        } finally {
            server.stop(100, 500)
            upstreamClient.close()
            proxyScope.cancel()
            tmpDir.deleteRecursively()
        }
    }

    private data class RawResponse(
        val status: Int,
        val contentLength: Long?,
        val contentRange: String?,
        val body: ByteArray,
    )

    private fun httpGet(
        url: String,
        range: String? = null,
        onBytesReceived: ((Long) -> Unit)? = null,
    ): RawResponse {
        val conn = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 5_000
            conn.readTimeout = 10_000
            if (range != null) conn.setRequestProperty(HttpHeaders.Range, range)
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val body = stream?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                    onBytesReceived?.invoke(total)
                }
                out.toByteArray()
            } ?: ByteArray(0)
            return RawResponse(
                status = status,
                contentLength = conn.getHeaderField(HttpHeaders.ContentLength)?.toLongOrNull(),
                contentRange = conn.getHeaderField(HttpHeaders.ContentRange),
                body = body,
            )
        } finally {
            conn.disconnect()
        }
    }

    @Test
    fun `chunks open-ended progressive request, retries dropped chunk without duplicates, and commits cache`() {
        val data = payloadBytes((1.5 * 1024 * 1024).toInt())
        val requestedRanges = CopyOnWriteArrayList<String>()
        val chunk1FailedOnce = AtomicInteger(0)
        val half = 100_000
        val clientGotHalfChunk1 = CompletableDeferred<Unit>()

        val engine = MockEngine { request ->
            val range = request.headers[HttpHeaders.Range] ?: ""
            requestedRanges += range
            val bounds = parseRange(range, data.size.toLong())!!
            val slice = data.copyOfRange(bounds.first.toInt(), bounds.second.toInt() + 1)
            val headers = headersOf(
                HttpHeaders.ContentType to listOf("audio/webm"),
                HttpHeaders.ContentRange to listOf("bytes ${bounds.first}-${bounds.second}/${data.size}"),
                HttpHeaders.AcceptRanges to listOf("bytes")
            )
            if (bounds.first == FIRST_CHUNK_BYTES && chunk1FailedOnce.compareAndSet(0, 1)) {
                val failingChannel = CoroutineScope(Dispatchers.IO).writer {
                    channel.writeFully(slice, 0, half)
                    channel.flush()
                    // Wait until the client actually receives the partial bytes so the proxy's
                    // cursor has provably advanced before the upstream connection drops.
                    clientGotHalfChunk1.await()
                    throw IOException("simulated mid-chunk reset")
                }.channel
                respond(
                    content = failingChannel,
                    status = HttpStatusCode.PartialContent,
                    headers = headers
                )
            } else {
                respond(
                    content = ByteReadChannel(slice),
                    status = HttpStatusCode.PartialContent,
                    headers = headers
                )
            }
        }

        withProxy(engine, "chunk-t1", listOf("https://cdn.example/t1.webm")) { baseUrl, cacheManager ->
            val response = httpGet("$baseUrl/stream/chunk-t1") { total ->
                if (total >= FIRST_CHUNK_BYTES + half) clientGotHalfChunk1.complete(Unit)
            }
            assertEquals(HttpStatusCode.OK.value, response.status)
            assertEquals(data.size.toLong(), response.contentLength)
            assertContentEquals(data, response.body)

            // Verify chunking sequence: 0..256KB-1, then 256KB..1.25MB-1 (dropped at +100KB),
            // retry from exact cursor 256KB+100KB, then final tail chunk.
            assertEquals("bytes=0-${FIRST_CHUNK_BYTES - 1}", requestedRanges[0])
            assertEquals("bytes=$FIRST_CHUNK_BYTES-${FIRST_CHUNK_BYTES + NEXT_CHUNK_BYTES - 1}", requestedRanges[1])
            assertEquals(
                "bytes=${FIRST_CHUNK_BYTES + 100_000}-${FIRST_CHUNK_BYTES + NEXT_CHUNK_BYTES - 1}",
                requestedRanges[2]
            )
            assertEquals(
                "bytes=${FIRST_CHUNK_BYTES + NEXT_CHUNK_BYTES}-${data.lastIndex}",
                requestedRanges[3]
            )

            val cached = cacheManager.findCachedEntry("chunk-t1")
            assertNotNull(cached)
            assertEquals(data.size.toLong(), cached.second.sizeBytes)
            val cachedBytes = FileSystem.SYSTEM.source(cached.first).buffer().use { it.readByteArray() }
            assertContentEquals(data, cachedBytes)
        }
    }

    @Test
    fun `refreshes URL mid-stream on 403 and resumes seamlessly from exact cursor`() {
        val data = payloadBytes(600_000)
        val seenUrls = CopyOnWriteArrayList<String>()

        val engine = MockEngine { request ->
            val url = request.url.toString()
            seenUrls += url
            val range = request.headers[HttpHeaders.Range]!!
            val bounds = parseRange(range, data.size.toLong())!!
            if (bounds.first >= FIRST_CHUNK_BYTES && url.endsWith("old.webm")) {
                respond(
                    content = ByteReadChannel.Empty,
                    status = HttpStatusCode.Forbidden,
                    headers = headersOf(HttpHeaders.ContentType, "text/plain")
                )
            } else {
                val slice = data.copyOfRange(bounds.first.toInt(), bounds.second.toInt() + 1)
                respond(
                    content = ByteReadChannel(slice),
                    status = HttpStatusCode.PartialContent,
                    headers = headersOf(
                        HttpHeaders.ContentType to listOf("audio/webm"),
                        HttpHeaders.ContentRange to listOf("bytes ${bounds.first}-${bounds.second}/${data.size}")
                    )
                )
            }
        }

        withProxy(
            engine,
            "refresh-t1",
            listOf("https://cdn.example/old.webm", "https://cdn.example/fresh.webm")
        ) { baseUrl, cacheManager ->
            val response = httpGet("$baseUrl/stream/refresh-t1", range = "bytes=0-")
            assertEquals(HttpStatusCode.PartialContent.value, response.status)
            assertEquals("bytes 0-${data.lastIndex}/${data.size}", response.contentRange)
            assertContentEquals(data, response.body)
            assertEquals(true, seenUrls.any { it.endsWith("fresh.webm") })
            assertNotNull(cacheManager.findCachedEntry("refresh-t1"))
        }
    }

    @Test
    fun `falls back cleanly on 200 non-range upstream and malformed content type`() {
        val data = payloadBytes(50_000)
        val engine = MockEngine {
            respond(
                content = ByteReadChannel(data),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "not a valid content type;;")
            )
        }

        withProxy(engine, "fallback-t1", listOf("https://cdn.example/full.webm")) { baseUrl, cacheManager ->
            val response = httpGet("$baseUrl/stream/fallback-t1")
            assertEquals(HttpStatusCode.OK.value, response.status)
            assertContentEquals(data, response.body)
            assertNotNull(cacheManager.findCachedEntry("fallback-t1"))
        }
    }

    @Test
    fun `bounded probe range passes through without chunking or caching`() {
        val data = payloadBytes(10_000)
        val requestedRanges = CopyOnWriteArrayList<String>()
        val engine = MockEngine { request ->
            val range = request.headers[HttpHeaders.Range].orEmpty()
            requestedRanges += range
            respond(
                content = ByteReadChannel(data.copyOfRange(0, 2)),
                status = HttpStatusCode.PartialContent,
                headers = headersOf(
                    HttpHeaders.ContentType to listOf("audio/mp4"),
                    HttpHeaders.ContentRange to listOf("bytes 0-1/${data.size}")
                )
            )
        }

        withProxy(engine, "probe-t1", listOf("https://cdn.example/probe.m4a")) { baseUrl, cacheManager ->
            val response = httpGet("$baseUrl/stream/probe-t1", range = "bytes=0-1")
            assertEquals(HttpStatusCode.PartialContent.value, response.status)
            assertEquals(listOf("bytes=0-1"), requestedRanges)
            assertContentEquals(data.copyOfRange(0, 2), response.body)
            assertNull(cacheManager.findCachedEntry("probe-t1"))
        }
    }
}
