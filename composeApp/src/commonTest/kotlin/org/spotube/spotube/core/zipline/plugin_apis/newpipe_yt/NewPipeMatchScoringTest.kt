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

package org.spotube.spotube.core.zipline.plugin_apis.newpipe_yt

import co.touchlab.kermit.Logger
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbumType
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.track.MetadataTrack
import org.spotube.spotube.core.newpipe.VideoSearchResult
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NewPipeMatchScoringTest {
    private lateinit var api: RealNewPipeAudioAPI

    @BeforeTest
    fun setup() {
        runCatching { stopKoin() }
        startKoin {
            modules(module {
                factory { (tag: String?) -> Logger.withTag(tag ?: "test") }
            })
        }
        api = RealNewPipeAudioAPI()
    }

    @AfterTest
    fun teardown() {
        runCatching { stopKoin() }
    }

    private fun track(title: String, artist: String, durationMs: Long = 200_000L): MetadataTrack {
        val a = MetadataArtist.Basic("a1", artist, emptyList(), null)
        val album = MetadataAlbum.Detailed(
            releaseDate = null,
            genres = emptyList(),
            trackCount = 1,
            id = "al1",
            title = "Album",
            description = null,
            thumbnails = emptyList(),
            albumType = MetadataAlbumType.Album,
            artists = listOf(a),
            externalUri = null,
        )
        return MetadataTrack(
            id = "t1",
            title = title,
            durationMs = durationMs,
            trackNumber = 1,
            discNumber = 1,
            artists = listOf(a),
            album = album,
            thumbnails = emptyList(),
            explicit = false,
            popularity = 50,
            isrcCode = null,
            externalUri = null,
        )
    }

    private fun video(id: String, title: String, uploader: String, durationMs: Long = 200_000L) =
        VideoSearchResult(
            id = id,
            title = title,
            uploader = uploader,
            durationMs = durationMs,
            thumbnailUrl = "https://img.example.com/$id.jpg",
            url = "https://www.youtube.com/watch?v=$id",
        )

    @Test
    fun penalizesUnrequestedVariantsBelowOriginal() {
        val requested = track("Blinding Lights", "The Weeknd", 200_000L)
        val original = api.transformVideo(
            requested,
            video("orig1234567", "Blinding Lights", "The Weeknd - Topic", 200_000L)
        )
        val slowed = api.transformVideo(
            requested,
            video("slow1234567", "Blinding Lights (Slowed + Reverb)", "The Weeknd", 230_000L)
        )
        val karaoke = api.transformVideo(
            requested,
            video("kara1234567", "Blinding Lights Karaoke", "Sing Along", 200_000L)
        )
        val cover = api.transformVideo(
            requested,
            video("covr1234567", "Blinding Lights Acoustic Cover", "Random Singer", 200_000L)
        )

        assertTrue(original.confidence >= 0.8f, "Expected strong original match, got ${original.confidence}")
        assertTrue(original.confidence > slowed.confidence, "Original should beat slowed+reverb")
        assertTrue(slowed.confidence < original.confidence - 0.25f)
        assertTrue(karaoke.confidence < 0.3f, "Karaoke should be rejected below minConfidence, got ${karaoke.confidence}")
        assertTrue(cover.confidence < 0.3f, "Cover should be rejected below minConfidence, got ${cover.confidence}")
    }

    @Test
    fun rewardsRequestedVariant() {
        val requested = track("Midnight City (Remix)", "M83", 240_000L)
        val remix = api.transformVideo(
            requested,
            video("rmx12345678", "Midnight City (Remix)", "M83", 240_000L)
        )
        val plain = api.transformVideo(
            requested,
            video("pln12345678", "Midnight City", "M83", 240_000L)
        )
        assertTrue(remix.confidence > plain.confidence, "Requested remix should outrank plain version")
    }

    @Test
    fun usesWordBoundariesForShortTitlesAndArtists() {
        val requested = track("Go", "Ai", 180_000L)
        val unrelated = api.transformVideo(
            requested,
            video("bad12345678", "Going Through The Rain", "Mainstream Beats", 300_000L)
        )
        assertEquals(0f, unrelated.confidence, "Substring matches 'go' in 'going' and 'ai' in 'rain' must score 0")
    }
}
