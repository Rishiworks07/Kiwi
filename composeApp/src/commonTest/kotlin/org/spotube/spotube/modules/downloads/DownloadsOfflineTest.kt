package org.spotube.spotube.modules.downloads

import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaFolder
import org.spotube.spotube.modules.library.local_tracks.media.LocalMediaTrack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadsOfflineTest {
    @Test
    fun persistedRoundTripPreservesMetadataAndBuildsLocalQueueEntry() {
        val item = DownloadItem(
            id = "track_1",
            title = "Midnight Drive",
            artists = "Artist One, Artist Two",
            album = "Night EP",
            status = DownloadStatus.Completed,
            progress = 1f,
            totalBytes = 4_200_000L,
            downloadedBytes = 4_200_000L,
            savedLocation = "/storage/emulated/0/Download/KIWI/Artist One - Midnight Drive.m4a",
            durationMs = 215_000L,
            artworkUrl = "https://example.com/art.jpg",
            trackId = "t1",
            completedAtEpochMs = 1_700_000_000_000L,
        )

        val persisted = assertNotNull(item.toPersistedDownload())
        val restored = persisted.toDownloadItem()
        assertEquals(DownloadStatus.Completed, restored.status)
        assertEquals(item.savedLocation, restored.savedLocation)
        assertEquals(item.artworkUrl, restored.artworkUrl)
        assertEquals(item.durationMs, restored.durationMs)
        assertEquals(item.trackId, restored.trackId)

        val queueEntry = assertNotNull(restored.toQueueEntry())
        assertEquals("Midnight Drive", queueEntry.name)
        assertEquals(listOf("Artist One", "Artist Two"), queueEntry.artists)
        assertEquals("Night EP", queueEntry.album)
        assertEquals(215_000L, queueEntry.duration)
        assertEquals(item.savedLocation, queueEntry.url)
    }

    @Test
    fun incompleteOrMissingPathItemsDoNotPersistOrPlay() {
        val downloading = DownloadItem("d1", "Song", "Artist", null, DownloadStatus.Downloading, 0.5f)
        val noPath = DownloadItem("d2", "Song", "Artist", null, DownloadStatus.Completed, 1f)
        assertNull(downloading.toPersistedDownload())
        assertNull(downloading.toQueueEntry())
        assertNull(noPath.toPersistedDownload())
        assertNull(noPath.toQueueEntry())
    }

    @Test
    fun mergeAndDeduplicateKeepNewestEntryPerSavedLocation() {
        val older = DownloadItem(
            id = "old",
            title = "Track",
            artists = "Artist",
            album = null,
            status = DownloadStatus.Completed,
            progress = 1f,
            savedLocation = "content://media/external/downloads/42",
            completedAtEpochMs = 100L,
        )
        val newer = older.copy(id = "new", completedAtEpochMs = 200L)
        val persisted = deduplicateCompletedByLocation(listOf(older, newer))
        assertEquals(listOf("new"), persisted.map { it.id })

        val merged = mergePersistedDownloads(
            existing = mapOf("active" to DownloadItem("active", "Live", "A", null, DownloadStatus.Downloading)),
            persisted = persisted,
        )
        assertEquals(setOf("active", "new"), merged.keys)

        // Already-present completed file at the same location is not duplicated by restore.
        val noDup = mergePersistedDownloads(existing = mapOf("new" to newer), persisted = persisted)
        assertEquals(1, noDup.size)
        assertTrue("new" in noDup)
    }

    @Test
    fun downloadsUiStateCountsOnlyItemsWithSavedLocationAsPlayable() {
        val state = downloadsUiState(
            listOf(
                DownloadItem("1", "Playable", "Artist", null, DownloadStatus.Completed, 1f, savedLocation = "/tmp/a.m4a", artworkUrl = "https://img/a.jpg"),
                DownloadItem("2", "Legacy", "Artist", null, DownloadStatus.Completed, 1f),
                DownloadItem("3", "Queued", "Artist", null, DownloadStatus.Queued),
            )
        )
        assertEquals(2, state.completedCount)
        assertEquals(1, state.playableCount)
        assertEquals(1, state.activeCount)
        assertEquals(0, state.failedCount)
        assertFalse(state.canClearFailed)
        val playableRow = state.items.first { it.id == "1" }
        assertTrue(playableRow.isPlayable)
        assertEquals("https://img/a.jpg", playableRow.artworkUrl)
    }

    @Test
    fun mergeDiscoveredDownloadsFindsKiwiFolderTracksAndSkipsDuplicatesOrDeleted() {
        val kiwiFolder = "/storage/emulated/0/Download/KIWI"
        val existingTrack = LocalMediaTrack(
            path = "content://media/external/audio/1",
            name = "Already Known",
            artists = listOf("Artist A"),
            durationMs = 180_000L,
            browserPath = "$kiwiFolder/Artist A - Already Known.m4a",
        )
        val rediscoveredTrack = LocalMediaTrack(
            path = "content://media/external/audio/2",
            name = "Previously Cleared",
            artists = listOf("Artist B"),
            durationMs = 210_000L,
            browserPath = "$kiwiFolder/Artist B - Previously Cleared.m4a",
        )
        val deletedTrack = LocalMediaTrack(
            path = "content://media/external/audio/3",
            name = "Deleted Song",
            artists = listOf("Artist C"),
            durationMs = 190_000L,
            browserPath = "$kiwiFolder/Artist C - Deleted Song.m4a",
        )
        val otherLocalTrack = LocalMediaTrack(
            path = "/storage/emulated/0/Music/Other.mp3",
            name = "Other Local Song",
            artists = listOf("Someone"),
            durationMs = 200_000L,
        )

        val folders = listOf(
            LocalMediaFolder(kiwiFolder, "KIWI", listOf(existingTrack, rediscoveredTrack, deletedTrack)),
            LocalMediaFolder("/storage/emulated/0/Music", "Music", listOf(otherLocalTrack)),
        )
        val existing = mapOf(
            "saved_1" to DownloadItem(
                id = "saved_1",
                title = "Already Known",
                artists = "Artist A",
                album = null,
                status = DownloadStatus.Completed,
                progress = 1f,
                savedLocation = existingTrack.browserPath,
            )
        )

        val merged = mergeDiscoveredDownloads(
            existing = existing,
            folders = folders,
            downloadFolder = "$kiwiFolder/",
            deletedPaths = setOf(deletedTrack.path),
        )

        assertEquals(setOf("saved_1", "disk:${rediscoveredTrack.path}"), merged.keys)
        val added = assertNotNull(merged["disk:${rediscoveredTrack.path}"])
        assertEquals("Previously Cleared", added.title)
        assertEquals("Artist B", added.artists)
        assertEquals(DownloadStatus.Completed, added.status)
        assertEquals(rediscoveredTrack.path, added.savedLocation)
    }

    @Test
    fun downloadsUiStateEnablesClearFailedOnlyForFailedOrCancelledItems() {
        val onlyCompleted = downloadsUiState(
            listOf(DownloadItem("1", "Song", "Artist", null, DownloadStatus.Completed, 1f, savedLocation = "/tmp/a.m4a"))
        )
        assertFalse(onlyCompleted.canClearFailed)

        val withFailed = downloadsUiState(
            listOf(
                DownloadItem("1", "Song", "Artist", null, DownloadStatus.Completed, 1f, savedLocation = "/tmp/a.m4a"),
                DownloadItem("2", "Bad", "Artist", null, DownloadStatus.Failed("network")),
                DownloadItem("3", "Stopped", "Artist", null, DownloadStatus.Cancelled),
            )
        )
        assertEquals(2, withFailed.failedCount)
        assertTrue(withFailed.canClearFailed)
    }
}
