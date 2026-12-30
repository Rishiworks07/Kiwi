/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package org.spotube.spotube.core.server

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import okio.buffer
import okio.use
import org.spotube.spotube.core.paths.Paths
import org.spotube.spotube.modules.settings.UserSettings
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class CacheManagerTest {

    @Test
    fun `commitCacheEntry completes without self-deadlocking cacheMutex`() = runTest {
        val tmpDir = Files.createTempDirectory("kiwi-cache-test").toFile()
        try {
            val dirPath = tmpDir.absolutePath
            val audioFile = dirPath.toPath() / "song.m4a".toPath()
            FileSystem.SYSTEM.sink(audioFile).buffer().use { it.write(ByteArray(128) { 7 }) }

            val cacheManager = CacheManager(
                paths = Paths(),
                settingsRepository = FakeUserSettingsSource(UserSettings(cacheFolder = dirPath))
            )

            // Previously deadlocked forever because commitCacheEntry called readCacheIndex()
            // while already holding the non-reentrant cacheMutex.
            withTimeout(3.seconds) {
                cacheManager.commitCacheEntry(
                    trackId = "t1",
                    filename = "song.m4a",
                    sizeBytes = 128L,
                    contentType = "audio/mp4"
                )
            }

            val found = cacheManager.findCachedEntry("t1")
            assertNotNull(found)
            assertEquals(128L, found.second.sizeBytes)
            assertEquals("audio/mp4", found.second.contentType)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `findCachedEntry drops stale entry when file size does not match`() = runTest {
        val tmpDir = Files.createTempDirectory("kiwi-cache-mismatch").toFile()
        try {
            val dirPath = tmpDir.absolutePath
            val audioFile = dirPath.toPath() / "song.m4a".toPath()
            FileSystem.SYSTEM.sink(audioFile).buffer().use { it.write(ByteArray(64) { 1 }) }

            val cacheManager = CacheManager(
                paths = Paths(),
                settingsRepository = FakeUserSettingsSource(UserSettings(cacheFolder = dirPath))
            )
            cacheManager.commitCacheEntry("t1", "song.m4a", sizeBytes = 128L, contentType = "audio/mp4")

            assertNull(cacheManager.findCachedEntry("t1"))
            assertEquals(0, cacheManager.readCacheIndex().entries.size)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `parseRange handles suffix ranges, whitespace, case-insensitivity, and overflow`() {
        assertEquals(500L to 999L, parseRange("bytes=-500", 1000L))
        assertEquals(0L to 999L, parseRange("bytes=-5000", 1000L))
        assertNull(parseRange("bytes=-0", 1000L))
        assertEquals(0L to 999L, parseRange("bytes=0-", 1000L))
        assertEquals(100L to 200L, parseRange("BYTES = 100 - 200", 1000L))
        assertNull(parseRange("bytes=999999999999999999999999-", 1000L))
        assertNull(parseRange("bytes=1000-1005", 1000L))
        assertNull(parseRange("bytes=0-10", 0L))
    }
}
