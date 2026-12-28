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

import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CacheManagerFilenameTest {
    private fun track(id: String, title: String, artist: String) = MetadataTrack(
        id = id,
        title = title,
        artists = listOf(
            MetadataArtist.Basic(
                id = "a1",
                name = artist,
                thumbnails = emptyList(),
                externalUri = null
            )
        ),
        album = null,
        durationMs = 180_000L,
        trackNumber = 1,
        discNumber = 1,
        thumbnails = emptyList(),
        explicit = false,
        popularity = 0,
        externalUri = null,
        isrcCode = null
    )

    @Test
    fun distinctTrackIdsWithSameTitleAndArtistDoNotCollide() {
        val original = track(id = "track-original", title = "Sunset", artist = "Artist")
        val remaster = track(id = "track-remaster", title = "Sunset", artist = "Artist")

        val fileA = CacheManager.buildCacheFilename(original, "audio/mpeg") { "mp3" }
        val fileB = CacheManager.buildCacheFilename(remaster, "audio/mpeg") { "mp3" }

        assertNotEquals(fileA, fileB)
        assertTrue(fileA.endsWith(".mp3"))
        assertTrue(fileB.endsWith(".mp3"))
    }

    @Test
    fun veryLongNamesAreCappedSafelyUnderFilesystemLimits() {
        val longTrack = track(
            id = "long-track-id",
            title = "Title ".repeat(60),
            artist = "Artist ".repeat(40)
        )

        val filename = CacheManager.buildCacheFilename(longTrack, "audio/mp4") { "m4a" }
        // 140 base + '-' + 12 hash + '.m4a' = 157 chars max (well under 255 bytes).
        assertTrue(filename.length <= 160, "Expected <= 160 chars, got ${filename.length}: $filename")
        assertTrue(filename.endsWith(".m4a"))
    }
}
