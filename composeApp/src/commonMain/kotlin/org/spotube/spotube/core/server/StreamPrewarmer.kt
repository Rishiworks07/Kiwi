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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.spotube.spotube.core.audioplayer.AudioPlayerInterface
import org.spotube.spotube.core.audioplayer.AudioPlayerQueue
import org.spotube.spotube.core.audioplayer.LoopState
import org.spotube.spotube.core.audioplayer.PlayerState
import org.spotube.spotube.core.audioplayer.QueueEntry
import org.spotube.spotube.core.audioplayer.crossfade.naturalNextIndex
import org.spotube.spotube.core.di.injectLogger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Lightly pre-resolves the next queue track's stream URL (metadata only, no audio bytes) once the
 * current track has played steadily for [PREWARM_AFTER_START]. Keeps track transitions snappy
 * even when music caching, normalization, or smart transitions are disabled, without competing
 * with the current track's bandwidth or firing wasted lookups during rapid skips.
 */
class StreamPrewarmer(
    private val audioPlayer: AudioPlayerInterface,
    private val queue: AudioPlayerQueue,
    private val streamingUrlRepository: StreamingUrlRepository,
    private val cacheManager: CacheManager,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : KoinComponent {
    private val logger by injectLogger<StreamPrewarmer>()
    private var prewarmJob: Pair<String, Job>? = null

    init {
        val ready = combine(audioPlayer.playerStateFlow, audioPlayer.positionFlow) { state, position ->
            state == PlayerState.PLAYING && position >= PREWARM_AFTER_START
        }.distinctUntilChanged()

        val nextTrack = combine(
            audioPlayer.currentMediaItemFlow,
            audioPlayer.playlistFlow,
            audioPlayer.loopStateFlow,
            queue.queueFlow,
        ) { current, playlist, loop, entries ->
            if (loop == LoopState.ONE) return@combine null
            val nextIdx = naturalNextIndex(playlist, current, loop) ?: return@combine null
            val nextItem = playlist.getOrNull(nextIdx) ?: return@combine null
            val match = entries.firstOrNull { entry ->
                entry is QueueEntry.StreamingTrack &&
                    ((entry.url.isNotBlank() && entry.url == nextItem.url) ||
                        (nextItem.url.startsWith("http://127.0.0.1:") &&
                            nextItem.url.substringBefore('?').endsWith("/${entry.track.id}")))
            } as? QueueEntry.StreamingTrack
            match?.track
        }.distinctUntilChanged { a, b -> a?.id == b?.id }

        scope.launch {
            combine(ready, nextTrack) { isReady, track -> isReady to track }
                .distinctUntilChanged()
                .collect { (isReady, track) ->
                    if (!isReady || track == null) {
                        cancelStale(track?.id)
                        return@collect
                    }
                    if (prewarmJob?.first == track.id && prewarmJob?.second?.isActive == true) {
                        return@collect
                    }
                    cancelStale(track.id)
                    lateinit var job: Job
                    job = scope.launch {
                        try {
                            if (cacheManager.findCachedEntry(track.id) != null) return@launch
                            if (streamingUrlRepository.hasValidCachedStreamUrl(track.id)) return@launch
                            logger.d { "Pre-warming stream URL for next track ${track.id} ('${track.title}')" }
                            streamingUrlRepository.resolveStreamInfo(track)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logger.d { "Stream URL pre-warm failed for ${track.id}: ${e.message}" }
                        } finally {
                            if (prewarmJob?.second === job) {
                                prewarmJob = null
                            }
                        }
                    }
                    prewarmJob = track.id to job
                }
        }
    }

    private fun cancelStale(keepTrackId: String?) {
        val current = prewarmJob ?: return
        if (current.first != keepTrackId) {
            current.second.cancel()
            prewarmJob = null
        }
    }

    companion object {
        val PREWARM_AFTER_START: Duration = 3.seconds
    }
}
