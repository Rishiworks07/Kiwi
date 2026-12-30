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

package org.spotube.spotube.core.audioplayer

import org.spotube.plugin_interfaces.plugin_apis.audio.StreamProtocol
import org.spotube.spotube.core.di.injectLogger
import org.spotube.spotube.modules.blacklist.BlacklistRepository
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaCacheRepository
import org.spotube.spotube.modules.plugin.PluginProvider
import org.spotube.spotube.modules.podcast.isPodcastTrackId
import org.spotube.spotube.modules.settings.SettingsProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class DeviceAudioPlayerQueue(
    private val audioPlayer: AudioPlayerInterface,
    private val settingsProvider: SettingsProvider,
    private val repository: QueueStateRepository,
    private val pluginProvider: PluginProvider,
    private val blacklistRepository: BlacklistRepository,
    private val errorRetryDelay: Duration = DEFAULT_ERROR_RETRY_DELAY,
    private val activeProxyPort: suspend () -> Int = {
        settingsProvider.settingsState.mapNotNull { it?.playbackProxyServerPort }.first()
    }) : AudioPlayerQueue, KoinComponent {

    private val logger by injectLogger<DeviceAudioPlayerQueue>()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val entryByMediaUrl = MutableStateFlow<Map<String, QueueEntry>>(emptyMap())
    private val currentCollectionEntryState = MutableStateFlow<QueueCollectionEntry?>(null)
    private val collectionHistoryState = MutableStateFlow<List<QueueCollectionEntry>>(emptyList())

    private val queueMutex = Mutex()
    private var persistJob: kotlinx.coroutines.Job? = null
    private val persistLock = Mutex()
    private val _playbackErrors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    override val playbackErrorFlow: Flow<String> = _playbackErrors.asSharedFlow()

    @Volatile
    private var userInteractedWithQueue = false

    private var isRestoringPersistedState = true

    // Eagerly: callers read `.value` (the stream proxy looks up the track it's asked to play,
    // Jam follows the room). With WhileSubscribed, `.value` went stale whenever nothing on
    // screen was collecting, so the proxy answered "not in the queue" (404) for new tracks.
    override val queueFlow: StateFlow<List<QueueEntry>> = combine(
        audioPlayer.playlistFlow,
        entryByMediaUrl) { playlist, knownEntries ->
        playlist.map { mediaItem ->
            knownEntries[mediaItem.url] ?: mediaItem.toFallbackQueueEntry()
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override val currentQueueEntryFlow: StateFlow<QueueEntry?> = combine(
        audioPlayer.currentMediaItemFlow,
        entryByMediaUrl) { mediaItem, knownEntries ->
        mediaItem?.let { knownEntries[it.url] ?: it.toFallbackQueueEntry() }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    override val currentCollectionEntryFlow: StateFlow<QueueCollectionEntry?> =
        currentCollectionEntryState.asStateFlow()

    override val collectionHistoryFlow: StateFlow<List<QueueCollectionEntry>> =
        collectionHistoryState.asStateFlow()

    init {
        logger.d { "Initializing DeviceAudioPlayerQueue" }
        scope.launch {
            logger.d { "Starting restoration of persisted queue state" }
            restorePersistedState()
            isRestoringPersistedState = false
            logger.d { "Persisted queue state restoration completed" }
        }

        scope.launch {
            audioPlayer.playlistFlow.collect {
                logger.d { "Playlist changed, persisting queue state" }
                persistQueueStateIfReady()
            }
        }

        scope.launch {
            audioPlayer.currentMediaItemFlow.collect {
                logger.d { "Current media item changed, persisting queue state" }
                persistQueueStateIfReady()
            }
        }

        scope.launch {
            combine(
                audioPlayer.currentMediaItemFlow,
                audioPlayer.playlistFlow,
                audioPlayer.loopStateFlow) { currentMedia, playlist, loopState ->
                Triple(currentMedia, playlist, loopState)
            }.collect { (currentMedia, playlist, loopState) ->
                if (currentMedia == null || playlist.isEmpty()) return@collect
                if (loopState == LoopState.ALL || loopState == LoopState.ONE) return@collect

                val currentIndex = playlist.indexOfFirst { it.url == currentMedia.url }
                if (currentIndex < 0) return@collect

                val tracksAfterCurrent = playlist.size - currentIndex - 1
                if (tracksAfterCurrent <= 0) {
                    handleQueueCompletion()
                }
            }
        }

        scope.launch {
            audioPlayer.completionFlow.collect {
                handleTrackPlaybackCompleted()
            }
        }

        scope.launch {
            audioPlayer.errorFlow.collect { error ->
                handlePlaybackError(error)
            }
        }

        scope.launch {
            combine(audioPlayer.playerStateFlow, audioPlayer.positionFlow) { state, position ->
                state == PlayerState.PLAYING && position >= STABLE_PLAYBACK_THRESHOLD
            }.collect { isStable ->
                if (isStable) resetErrorRecoveryState()
            }
        }
    }

    override suspend fun load(
        entries: List<QueueEntry>,
        autoPlay: Boolean,
        startPosition: Int,
        collectionEntry: QueueCollectionEntry?) {
        logger.i { "Loading queue with ${entries.size} entries, autoPlay=$autoPlay, startPosition=$startPosition" }
        val resolved = resolveMediaItems(entries)
        val mediaItems = resolved.map { it.first }
        if (mediaItems.isEmpty()) {
            logger.w { "load: no valid media items after filtering blanks" }
        }
        val normalizedStartPosition =
            if (mediaItems.isEmpty()) 0 else startPosition.coerceIn(0, mediaItems.lastIndex)
        logger.d { "Normalized start position: $startPosition -> $normalizedStartPosition" }
        userInteractedWithQueue = true
        // Keep metadata and player state atomic even if the caller's UI scope is cancelled mid-tap.
        withContext(NonCancellable) {
            queueMutex.withLock {
                resetErrorRecoveryState()
                updateCollectionContext(collectionEntry)
                // Update entry metadata BEFORE notifying the native player so StreamProxy never
                // sees stale/fallback LocalTrack entries and wrongly rejects a new track with 499/404.
                entryByMediaUrl.value = entriesByUrl(resolved)
                audioPlayer.load(mediaItems, autoPlay, normalizedStartPosition)
                persistQueueStateIfReady()
            }
        }
        logger.i { "Queue loaded successfully" }
    }

    override suspend fun addToQueue(entry: QueueEntry) {
        val mediaItem = entry.toMediaItem() ?: run {
            logger.w { "addToQueue: skipping entry with blank url" }
            return
        }
        logger.d { "Adding entry to queue: ${mediaItem.title}" }
        userInteractedWithQueue = true
        queueMutex.withLock {
            entryByMediaUrl.update { it + (mediaItem.url to entry) }
            audioPlayer.addMediaItem(mediaItem)
            persistQueueStateIfReady()
        }
        logger.d { "Entry added successfully" }
    }

    override suspend fun addAllToQueue(entries: List<QueueEntry>, collectionEntry: QueueCollectionEntry?) {
        if (entries.isEmpty()) {
            logger.d { "addAllToQueue called with empty list, skipping" }
            return
        }

        logger.i { "Adding ${entries.size} entries to queue" }
        val resolved = resolveMediaItems(entries)
        if (resolved.isEmpty()) {
            logger.w { "addAllToQueue: all entries had blank urls, skipping" }
            return
        }
        val mediaItems = resolved.map { it.first }
        userInteractedWithQueue = true
        queueMutex.withLock {
            entryByMediaUrl.update { it + entriesByUrl(resolved) }
            updateCollectionContext(collectionEntry)
            mediaItems.forEach { mediaItem ->
                audioPlayer.addMediaItem(mediaItem)
            }
            persistQueueStateIfReady()
        }
        logger.d { "All entries added successfully" }
    }

    override suspend fun addAllAfterCurrent(entries: List<QueueEntry>) {
        if (entries.isEmpty()) {
            logger.d { "addAllAfterCurrent called with empty list, skipping" }
            return
        }

        logger.i { "Adding ${entries.size} entries after current position" }
        val resolved = resolveMediaItems(entries)
        if (resolved.isEmpty()) {
            logger.w { "addAllAfterCurrent: all entries had blank urls, skipping" }
            return
        }
        userInteractedWithQueue = true
        queueMutex.withLock {
            entryByMediaUrl.update { it + entriesByUrl(resolved) }
            // Insert in reverse so [A, B, C] stays in order right after the current track.
            resolved.asReversed().forEach { (mediaItem, _) ->
                audioPlayer.insertMediaItemAtNextIndex(mediaItem)
            }
            persistQueueStateIfReady()
        }
        logger.d { "All entries added after current successfully" }
    }

    override suspend fun removeFromQueue(entry: QueueEntry) {
        val mediaUrl = entry.toMediaItem()?.url ?: return
        removeFromQueueByMediaUrl(mediaUrl)
    }

    override suspend fun removeFromQueueByMediaUrl(mediaUrl: String) {
        val mediaItem = audioPlayer.playlistFlow.value.firstOrNull { it.url == mediaUrl }
        if (mediaItem == null) {
            logger.w { "Attempted to remove non-existent media item: $mediaUrl" }
            return
        }
        logger.d { "Removing media item from queue: ${mediaItem.title}" }
        audioPlayer.removeMediaItem(mediaItem)
        val stillPresent = audioPlayer.playlistFlow.value.any { it.url == mediaUrl }
        if (!stillPresent) {
            entryByMediaUrl.update { it - mediaUrl }
        }
        persistQueueStateIfReady()
        logger.d { "Media item removed successfully" }
    }

    override suspend fun move(fromIndex: Int, toIndex: Int) {
        logger.d { "Moving queue item from index $fromIndex to $toIndex" }
        audioPlayer.moveMediaItem(fromIndex, toIndex)
        persistQueueStateIfReady()
        logger.d { "Queue item moved successfully" }
    }

    override suspend fun jumpTo(index: Int, autoPlay: Boolean) {
        val queueSize = audioPlayer.playlistFlow.value.size
        if (queueSize == 0) {
            logger.w { "jumpTo called with empty queue" }
            return
        }

        val normalizedIndex = index.coerceIn(0, queueSize - 1)
        logger.d { "Jumping to queue index $index (normalized: $normalizedIndex), autoPlay=$autoPlay" }
        resetErrorRecoveryState()
        resumeAtIndex(normalizedIndex, autoPlay)
    }

    override suspend fun reloadCurrent() {
        val current = currentQueueEntryFlow.value ?: run {
            logger.w { "reloadCurrent called with no current entry" }
            return
        }
        val queue = queueFlow.value

        // Using separate current index entry as the current track's source url has changed so it won't match
        val index = queue.indexOfFirst { entry ->
            when (entry) {
                is QueueEntry.StreamingTrack if current is QueueEntry.StreamingTrack ->
                    entry.track.id == current.track.id

                is QueueEntry.LocalTrack if current is QueueEntry.LocalTrack ->
                    entry.url == current.url && entry.name == current.name

                else -> false
            }
        }
        if (index < 0) {
            logger.w { "reloadCurrent: current entry not found in queue" }
            return
        }
        logger.i { "Reloading current track at queue index $index" }
        // Force a fresh stream prepare (ExoPlayer's jumpTo on the current index only seeks to 0:00).
        resetErrorRecoveryState()
        val playlist = audioPlayer.playlistFlow.value
        if (playlist.isNotEmpty() && index in playlist.indices) {
            queueMutex.withLock {
                audioPlayer.load(playlist, autoPlay = true, startPosition = index)
            }
            persistQueueStateIfReady()
        } else {
            jumpTo(index, autoPlay = true)
        }
    }

    override suspend fun clear() {
        logger.i { "Clearing queue and collection history" }
        userInteractedWithQueue = true
        queueMutex.withLock {
            resetErrorRecoveryState()
            persistLock.withLock {
                persistJob?.cancel()
                persistJob = null
            }
            entryByMediaUrl.value = emptyMap()
            currentCollectionEntryState.value = null
            collectionHistoryState.value = emptyList()
            audioPlayer.load(emptyList(), autoPlay = false, startPosition = 0)
            repository.clearState()
        }
        logger.i { "Queue cleared successfully" }
    }

    override suspend fun getQueue(): List<QueueEntry> {
        val knownEntries = entryByMediaUrl.value
        return audioPlayer.playlistFlow.value.map { mediaItem ->
            knownEntries[mediaItem.url] ?: mediaItem.toFallbackQueueEntry()
        }
    }

    override suspend fun getCurrentQueueEntry(): QueueEntry? {
        val mediaItem = audioPlayer.currentMediaItemFlow.value ?: return null
        return entryByMediaUrl.value[mediaItem.url] ?: mediaItem.toFallbackQueueEntry()
    }

    override suspend fun getCurrentCollectionEntry(): QueueCollectionEntry? {
        return currentCollectionEntryState.value
    }

    override suspend fun getCollectionHistory(): List<QueueCollectionEntry> {
        return collectionHistoryState.value
    }

    private val recommendationMutex = Mutex()
    private var endlessPlaybackSuppressed = false

    @Volatile
    private var lastRetriedUrl: String? = null
    @Volatile
    private var lastRetryStartedAt: kotlin.time.TimeMark? = null

    @Volatile
    private var consecutiveErrorSkips = 0

    override fun setEndlessPlaybackSuppressed(suppressed: Boolean) {
        endlessPlaybackSuppressed = suppressed
    }

    private fun resetErrorRecoveryState() {
        lastRetriedUrl = null
        lastRetryStartedAt = null
        consecutiveErrorSkips = 0
    }

    private suspend fun resumeAtIndex(index: Int, autoPlay: Boolean) {
        audioPlayer.jumpTo(index)
        if (autoPlay) {
            audioPlayer.play()
        }
        persistQueueStateIfReady()
    }

    private suspend fun handleQueueCompletion() {
        if (endlessPlaybackSuppressed) return
        if (!recommendationMutex.tryLock()) return
        try {
            fetchEndlessRecommendationsLockedIfNeeded()
        } finally {
            recommendationMutex.unlock()
        }
    }

    /**
     * When the last track finishes naturally (e.g. a recommendation fetch failed earlier or arrived
     * right after completion), ensures endless recommendations are loaded and resumes playback.
     */
    private suspend fun handleTrackPlaybackCompleted() {
        if (endlessPlaybackSuppressed) return
        val loopState = audioPlayer.loopStateFlow.value
        if (loopState == LoopState.ALL || loopState == LoopState.ONE) return

        val completedItem = audioPlayer.currentMediaItemFlow.value ?: return
        val initialPlaylist = audioPlayer.playlistFlow.value
        val currentIndex = initialPlaylist.indexOfFirst { it.url == completedItem.url }
        if (currentIndex < 0 || currentIndex < initialPlaylist.lastIndex) return

        val settings = settingsProvider.settingsState.value ?: return
        if (!settings.enableEndlessPlayback) return

        val addedStartIndex = recommendationMutex.withLock {
            if (endlessPlaybackSuppressed) return
            val playlist = audioPlayer.playlistFlow.value
            val idx = playlist.indexOfFirst { it.url == completedItem.url }
            if (idx < 0) return
            if (idx < playlist.lastIndex) {
                idx + 1
            } else {
                val sizeBefore = playlist.size
                fetchEndlessRecommendationsLockedIfNeeded()
                val updated = audioPlayer.playlistFlow.value
                if (updated.size > sizeBefore) sizeBefore else null
            }
        } ?: return

        if (audioPlayer.currentMediaItemFlow.value?.url == completedItem.url &&
            audioPlayer.playerStateFlow.value == PlayerState.COMPLETED
        ) {
            logger.i { "Resuming endless playback at index $addedStartIndex after track completion" }
            resetErrorRecoveryState()
            resumeAtIndex(addedStartIndex, autoPlay = true)
        }
    }

    private suspend fun handlePlaybackError(error: Throwable) {
        if (endlessPlaybackSuppressed) return
        val playlist = audioPlayer.playlistFlow.value
        val current = audioPlayer.currentMediaItemFlow.value ?: return
        val currentIndex = playlist.indexOfFirst { it.url == current.url }
        if (currentIndex < 0) return

        if (lastRetriedUrl != current.url) {
            lastRetriedUrl = current.url
            logger.w(error) { "Playback error on '${current.title}'; retrying once" }
            if (errorRetryDelay > Duration.ZERO) delay(errorRetryDelay)
            if (endlessPlaybackSuppressed || audioPlayer.currentMediaItemFlow.value?.url != current.url) return
            // Remember when the retry actually began so stale buffered errors emitted during the
            // wait window cannot immediately skip the track before the retry attempt even runs.
            if (errorRetryDelay > Duration.ZERO) {
                lastRetryStartedAt = kotlin.time.TimeSource.Monotonic.markNow()
            }
            resumeAtIndex(currentIndex, autoPlay = true)
            return
        }
        val started = lastRetryStartedAt
        if (started != null && started.elapsedNow() < 50.milliseconds) {
            logger.d { "Ignoring stale buffered error for '${current.title}' emitted before retry started" }
            return
        }
        lastRetryStartedAt = null

        lastRetriedUrl = null
        // Never silently swap a single-track manual search play for random endless radio.
        if (playlist.size <= 1) {
            logger.w(error) { "Playback failed on single-track queue '${current.title}'" }
            _playbackErrors.tryEmit("Couldn’t play “${current.title}”. Check your connection or try another source.")
            return
        }
        if (consecutiveErrorSkips >= MAX_CONSECUTIVE_ERROR_SKIPS) {
            logger.w(error) { "Stopping playback after $consecutiveErrorSkips consecutive failed tracks" }
            _playbackErrors.tryEmit("Playback stopped because several tracks couldn’t load.")
            return
        }
        consecutiveErrorSkips++

        val nextIndex = nextIndexAfterError(currentIndex, playlist)
        if (nextIndex != null) {
            logger.w(error) { "Skipping failed track '${current.title}' to index $nextIndex ($consecutiveErrorSkips/$MAX_CONSECUTIVE_ERROR_SKIPS)" }
            resumeAtIndex(nextIndex, autoPlay = true)
        } else {
            logger.w(error) { "Playback failed on '${current.title}' and no next track is available" }
            _playbackErrors.tryEmit("Couldn’t play “${current.title}”.")
        }
    }

    private suspend fun nextIndexAfterError(currentIndex: Int, playlist: List<MediaItem>): Int? {
        val loopState = audioPlayer.loopStateFlow.value
        if (currentIndex + 1 < playlist.size) return currentIndex + 1
        if (loopState == LoopState.ALL && playlist.size > 1) return 0
        if (loopState == LoopState.NONE && settingsProvider.settingsState.value?.enableEndlessPlayback == true) {
            return recommendationMutex.withLock {
                val latest = audioPlayer.playlistFlow.value
                val idx = latest.indexOfFirst { it.url == playlist[currentIndex].url }
                if (idx >= 0 && idx + 1 < latest.size) {
                    idx + 1
                } else {
                    val sizeBefore = latest.size
                    fetchEndlessRecommendationsLockedIfNeeded()
                    if (audioPlayer.playlistFlow.value.size > sizeBefore) sizeBefore else null
                }
            }
        }
        return null
    }

    private suspend fun fetchEndlessRecommendationsLockedIfNeeded() {
        if (endlessPlaybackSuppressed) return

        val settings = settingsProvider.settingsState.value ?: return
        if (!settings.enableEndlessPlayback) return

        val queue = queueFlow.value
        val streamingTracks = queue.filterIsInstance<QueueEntry.StreamingTrack>()
            .filterNot { isPodcastTrackId(it.track.id) }
        if (streamingTracks.isEmpty()) return

        val seedTracks = if (streamingTracks.size <= 5) {
            streamingTracks
        } else {
            val shuffled = streamingTracks.shuffled(Random)
            shuffled.take(5)
        }

        val seedTrackIds = seedTracks.map { it.track.id }
        if (seedTrackIds.isEmpty()) return

        logger.i { "Endless playback: fetching recommendations with ${seedTrackIds.size} seed tracks" }

        val metadataService = pluginProvider.selectedMetadataPlugin.value ?: run {
            logger.w { "Endless playback: no metadata plugin available" }
            return
        }

        try {
            val recommendations = metadataService.use {
                metadataTrackAPI.recommendationsBasedOnTracks(seedTrackIds, limit = 20)
            }

            if (recommendations.isEmpty()) {
                logger.w { "Endless playback: no recommendations returned" }
                return
            }

            val blacklistedTrackIds = blacklistRepository.blacklistedTracks.first().map { it.id }.toSet()
            val blacklistedArtistIds = blacklistRepository.blacklistedArtists.first().map { it.id }.toSet()

            val filteredRecommendations = recommendations.filter { track ->
                val trackBlacklisted = track.id in blacklistedTrackIds
                val artistBlacklisted = track.artists.any { it.id in blacklistedArtistIds }
                !trackBlacklisted && !artistBlacklisted
            }

            if (filteredRecommendations.isEmpty()) {
                logger.w { "Endless playback: all recommendations were blacklisted" }
                return
            }

            val newEntries = filteredRecommendations.map { track ->
                QueueEntry.StreamingTrack(track = track, url = "")
            }

            logger.i { "Endless playback: adding ${newEntries.size} recommended tracks to queue" }
            addAllToQueue(newEntries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Endless playback: failed to fetch recommendations" }
        }
    }

    private suspend fun restorePersistedState() {
        val state = repository.getPersistedState()
        if (state == null) {
            logger.d { "No persisted state found" }
            return
        }

        logger.i { "Restoring persisted state with ${state.entries.size} entries, currentIndex=${state.currentIndex}" }
        currentCollectionEntryState.value = state.currentCollectionEntry
        collectionHistoryState.value = state.collectionHistory.ifEmpty {
            state.currentCollectionEntry?.let(::listOf) ?: emptyList()
        }

        if (state.entries.isEmpty()) {
            logger.d { "Persisted state has no entries" }
            return
        }

        val restored = resolveMediaItems(withLocalCovers(state.entries))
        if (restored.isEmpty()) {
            logger.w { "restorePersistedState: all entries had blank urls" }
            return
        }
        val mediaItems = restored.map { it.first }
        val normalizedStartPosition = state.currentIndex.coerceIn(0, mediaItems.lastIndex)
        queueMutex.withLock {
            // If the user already tapped a track while startup restore was reading disk, keep their choice.
            if (userInteractedWithQueue || audioPlayer.playlistFlow.value.isNotEmpty()) {
                logger.i { "Skipping persisted queue restore because user already started playback" }
                return@withLock
            }
            entryByMediaUrl.value = entriesByUrl(restored)
            logger.d { "Loading restored playlist with normalized start position: ${state.currentIndex} -> $normalizedStartPosition" }
            audioPlayer.load(mediaItems, autoPlay = false, startPosition = normalizedStartPosition)
        }
        logger.i { "Persisted state restored successfully" }
    }

    /**
     * Converts each entry once. Looking every item's entry up again by converting the whole list
     * per item was quadratic: ~900k suspending conversions to start a 1353-track playlist.
     */
    private suspend fun resolveMediaItems(entries: List<QueueEntry>): List<Pair<MediaItem, QueueEntry>> =
        entries.mapNotNull { entry -> entry.toMediaItem()?.let { it to entry } }

    /** First entry wins for a repeated url, as before. */
    private fun entriesByUrl(resolved: List<Pair<MediaItem, QueueEntry>>): Map<String, QueueEntry> = buildMap {
        resolved.forEach { (item, entry) -> if (item.url !in this) put(item.url, entry) }
    }

    /** Local covers aren't persisted with the queue; look them up in the local media index. */
    private suspend fun withLocalCovers(entries: List<QueueEntry>): List<QueueEntry> {
        if (entries.none { it is QueueEntry.LocalTrack }) return entries
        val covers = runCatching {
            get<LocalMediaCacheRepository>().cacheFlow.first().folders
                .flatMap { it.tracks }
                .mapNotNull { track -> track.coverBytes?.let { track.path to it } }
                .toMap()
        }.getOrElse {
            logger.w(it) { "Couldn't read local media index for queue covers" }
            emptyMap()
        }
        if (covers.isEmpty()) return entries
        return entries.map { entry ->
            if (entry is QueueEntry.LocalTrack && entry.coverBytes == null) {
                covers[entry.url]?.let { entry.copy(coverBytes = it) } ?: entry
            } else entry
        }
    }

    /**
     * Runs from fire-and-forget collectors on a scope without an exception handler, where a
     * failed write (disk full, I/O error) would otherwise crash the app. Losing one save is fine.
     */
    private suspend fun persistQueueStateIfReady() {
        if (isRestoringPersistedState) return
        persistLock.withLock {
            persistJob?.cancel()
            persistJob = scope.launch {
                kotlinx.coroutines.delay(300.milliseconds)
                try {
                    persistQueueState()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.e(e) { "Failed to persist queue state" }
                }
            }
        }
    }

    private suspend fun persistQueueState() {
        if (isRestoringPersistedState) {
            logger.v { "Skipping persist: still restoring persisted state" }
            return
        }

        val queueEntries = getQueue()
        if (queueEntries.isEmpty()) {
            logger.d { "Persisting queue state: clearing state (queue is empty)" }
            repository.clearState()
            return
        }

        val playlist = audioPlayer.playlistFlow.value
        val currentMedia = audioPlayer.currentMediaItemFlow.value
        val currentIndex = currentMedia?.let { current ->
            playlist.indexOfFirst { it.url == current.url }.takeIf { it >= 0 }
        } ?: 0
        val normalizedCurrentIndex = currentIndex.coerceIn(0, queueEntries.lastIndex)

        logger.d { "Persisting queue state: ${queueEntries.size} entries, currentIndex=$currentIndex (normalized: $normalizedCurrentIndex)" }
        repository.saveState(
            PersistedQueueState(
                entries = queueEntries,
                currentIndex = normalizedCurrentIndex,
                currentCollectionEntry = currentCollectionEntryState.value,
                collectionHistory = collectionHistoryState.value)
        )
    }

    private fun updateCollectionContext(collectionEntry: QueueCollectionEntry?) {
        if (collectionEntry != null) {
            logger.d { "Updating collection context: ${collectionEntry.id}" }
        } else {
            logger.d { "Clearing collection context" }
        }

        currentCollectionEntryState.value = collectionEntry

        if (collectionEntry == null) return

        collectionHistoryState.update { history ->
            val updated = listOf(collectionEntry) + history.filterNot { it == collectionEntry }
            logger.v { "Collection history updated, size now: ${updated.size}" }
            updated
        }
    }

    private suspend fun QueueEntry.toMediaItem(): MediaItem? {
        return when (this) {
            is QueueEntry.StreamingTrack -> {
                val resolvedUrl = url.ifBlank { buildStreamingUrl(track.id, protocol) }
                if (resolvedUrl.isBlank()) return null
                MediaItem(
                    title = track.title,
                    artist = track.artists.joinToString(", ") { artist -> artist.name },
                    album = track.album?.title.orEmpty(),
                    duration = track.durationMs.milliseconds,
                    coverURL = artworkUrl.orEmpty(),
                    url = resolvedUrl,
                    protocol = protocol)
            }

            is QueueEntry.LocalTrack -> {
                if (url.isBlank()) return null
                MediaItem(
                    title = name,
                    artist = artists.joinToString(", "),
                    album = album.orEmpty(),
                    duration = duration.milliseconds,
                    coverURL = "",
                    url = url,
                    coverBytes = coverBytes?.takeIf { it.isNotEmpty() })
            }
        }
    }

    private fun MediaItem.toFallbackQueueEntry(): QueueEntry {
        return QueueEntry.LocalTrack(
            name = title,
            artists = artist.split(',').map { it.trim() }.filter { it.isNotEmpty() },
            duration = duration.inWholeMilliseconds,
            album = album.ifBlank { null },
            coverBytes = null,
            url = url)
    }

    private suspend fun buildStreamingUrl(trackId: String, protocol: StreamProtocol): String {
        val port: Int = activeProxyPort()
        val baseUrl = "http://127.0.0.1:$port"
        return when (protocol) {
            StreamProtocol.HLS, StreamProtocol.DASH -> "${baseUrl.trimEnd('/')}/manifest/$trackId"
            StreamProtocol.PROGRESSIVE -> "${baseUrl.trimEnd('/')}/stream/$trackId"
        }
    }

    private companion object {
        const val MAX_CONSECUTIVE_ERROR_SKIPS = 3
        val DEFAULT_ERROR_RETRY_DELAY = 600.milliseconds
        val STABLE_PLAYBACK_THRESHOLD = 2_000.milliseconds
    }
}
