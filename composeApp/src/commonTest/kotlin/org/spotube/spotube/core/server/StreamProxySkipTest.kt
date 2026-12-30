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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.audioplayer.QueueEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class StreamProxySkipTest {

    private fun entry(id: String) = QueueEntry.StreamingTrack(
        track = MetadataTrack(
            id = id,
            title = "Track $id",
            durationMs = 180_000,
            trackNumber = 1,
            discNumber = 1,
            artists = emptyList(),
            album = null,
            thumbnails = null,
            explicit = false,
            popularity = null,
            isrcCode = null,
            externalUri = null
        ),
        protocol = StreamProtocol.PROGRESSIVE,
        url = "http://127.0.0.1:8080/stream/$id"
    )

    @Test
    fun `isTrackRelevant allows current, next, wrap-around next, and rejects skipped tracks`() {
        val t1 = entry("t1")
        val t2 = entry("t2")
        val t3 = entry("t3")
        val t4 = entry("t4")
        val queue = listOf(t1, t2, t3, t4)

        assertTrue(isTrackRelevant("t1", t1, queue))
        assertTrue(isTrackRelevant("t2", t1, queue))
        assertFalse(isTrackRelevant("t3", t1, queue))
        assertFalse(isTrackRelevant("t4", t1, queue))

        // After advancing to t3, t1 and t2 are stale while t3 and t4 are relevant.
        assertFalse(isTrackRelevant("t1", t3, queue))
        assertFalse(isTrackRelevant("t2", t3, queue))
        assertTrue(isTrackRelevant("t3", t3, queue))
        assertTrue(isTrackRelevant("t4", t3, queue))

        // At last track, wrap-around index 0 stays relevant for LoopState.ALL prefetch.
        assertTrue(isTrackRelevant("t4", t4, queue))
        assertTrue(isTrackRelevant("t1", t4, queue))
        assertFalse(isTrackRelevant("t2", t4, queue))
        assertFalse(isTrackRelevant("t3", t4, queue))

        // Empty or null queue defaults to allowing the request.
        assertTrue(isTrackRelevant("any", null, queue))
        assertTrue(isTrackRelevant("any", t1, emptyList()))
    }

    @Test
    fun `skipSettleDelay aborts uncached track before calling block when user skips past it`() = runTest {
        val t1 = entry("t1")
        val t2 = entry("t2")
        val t3 = entry("t3")
        val t4 = entry("t4")
        val queue = MutableStateFlow<List<QueueEntry>>(listOf(t1, t2, t3, t4))
        val current = MutableStateFlow<QueueEntry?>(t1)
        var called = false

        val job = launch {
            assertFailsWith<StaleTrackException> {
                resolveWithSkipGuard(
                    trackId = "t1",
                    currentQueueEntryFlow = current,
                    queueFlow = queue,
                    skipSettleDelay = 200.milliseconds,
                    isCached = { false }
                ) {
                    called = true
                    "resolved"
                }
            }
        }

        // User skips t1 -> t3 before 200 ms settle completes.
        advanceTimeBy(100.milliseconds)
        current.value = t3
        advanceTimeBy(150.milliseconds)
        runCurrent()

        assertTrue(job.isCompleted)
        assertFalse(called)
    }

    @Test
    fun `cached track skips settle delay and resolves immediately`() = runTest {
        val t1 = entry("t1")
        val queue = MutableStateFlow<List<QueueEntry>>(listOf(t1))
        val current = MutableStateFlow<QueueEntry?>(t1)
        var resolved: String? = null

        val job = launch {
            resolved = resolveWithSkipGuard(
                trackId = "t1",
                currentQueueEntryFlow = current,
                queueFlow = queue,
                skipSettleDelay = 200.milliseconds,
                isCached = { true }
            ) {
                "cached-url"
            }
        }

        runCurrent()
        assertTrue(job.isCompleted)
        assertEquals("cached-url", resolved)
    }

    @Test
    fun `in-flight resolve is cancelled immediately when track becomes stale`() = runTest {
        val t1 = entry("t1")
        val t2 = entry("t2")
        val t3 = entry("t3")
        val t4 = entry("t4")
        val queue = MutableStateFlow<List<QueueEntry>>(listOf(t1, t2, t3, t4))
        val current = MutableStateFlow<QueueEntry?>(t1)
        val started = CompletableDeferred<Unit>()
        var cancelled = false
        var caughtStale = false

        val job = launch {
            try {
                resolveWithSkipGuard(
                    trackId = "t1",
                    currentQueueEntryFlow = current,
                    queueFlow = queue,
                    skipSettleDelay = 0.milliseconds,
                    isCached = { false }
                ) {
                    started.complete(Unit)
                    try {
                        awaitCancellation()
                    } catch (e: CancellationException) {
                        cancelled = true
                        throw e
                    }
                }
            } catch (_: StaleTrackException) {
                caughtStale = true
            }
        }

        started.await()
        // Move to t3 so t1 is neither current nor next.
        current.value = t3
        delay(1.milliseconds)
        runCurrent()

        assertTrue(job.isCompleted)
        assertTrue(cancelled)
        assertTrue(caughtStale)
    }

    @Test
    fun `wholeFileRangeRequest accepts full range and rejects small probes`() {
        assertTrue(wholeFileRangeRequest("bytes=0-"))
        assertTrue(wholeFileRangeRequest("BYTES = 0- "))
        assertFalse(wholeFileRangeRequest("bytes=0-1"))
        assertFalse(wholeFileRangeRequest("bytes=0-0"))
        assertFalse(wholeFileRangeRequest("bytes=1024-"))
    }
}
