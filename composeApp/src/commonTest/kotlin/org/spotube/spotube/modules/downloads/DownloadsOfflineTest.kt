package org.spotube.spotube.modules.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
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
        val playableRow = state.items.first { it.id == "1" }
        assertTrue(playableRow.isPlayable)
        assertEquals("https://img/a.jpg", playableRow.artworkUrl)
    }
}
