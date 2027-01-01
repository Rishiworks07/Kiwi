/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package org.spotube.spotube.modules.home

import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseGenre
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseItem
import org.spotube.plugin_interfaces.plugin_apis.metadata.browse.MetadataBrowseSection
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomePodcastsTest {

    private fun samplePlaylistItem() = MetadataBrowseItem.Playlist(
        MetadataPlaylist(
            id = "p1",
            title = "New Music Friday",
            description = null,
            thumbnails = emptyList(),
            trackCount = 50,
            externalUri = null,
            owner = null,
        )
    )

    @Test
    fun `filterNonEmptySections drops empty show and podcast headings`() {
        val sections = listOf(
            MetadataBrowseSection(title = "It's New Music Friday!", items = listOf(samplePlaylistItem())),
            MetadataBrowseSection(title = "Your shows", items = emptyList()),
            MetadataBrowseSection(title = "Popular with listeners of Faadu Fridays - A Horror Podcast", items = emptyList()),
        )

        val kept = filterNonEmptySections(sections)

        assertEquals(listOf("It's New Music Friday!"), kept.map { it.title })
        assertTrue(filterNonEmptySections(null).isEmpty())
    }

    @Test
    fun `sanitizeHomeGenres hides Audiobooks and preserves existing Podcasts chip`() {
        val raw = listOf(
            MetadataBrowseGenre(id = "all", name = "All"),
            MetadataBrowseGenre(id = "music", name = "Music"),
            MetadataBrowseGenre(id = "podcasts", name = "Podcasts"),
            MetadataBrowseGenre(id = "audiobooks", name = "Audiobooks"),
        )

        val sanitized = sanitizeHomeGenres(raw)

        assertEquals(listOf("All", "Music", "Podcasts"), sanitized.map { it.name })
        assertFalse(sanitized.any(::isUnsupportedHomeGenre))
    }

    @Test
    fun `sanitizeHomeGenres adds synthetic Podcasts chip after Music when missing`() {
        val raw = listOf(
            MetadataBrowseGenre(id = "all", name = "All"),
            MetadataBrowseGenre(id = "music", name = "Music"),
            MetadataBrowseGenre(id = "moods", name = "Moods"),
            MetadataBrowseGenre(id = "audiobooks_en", name = "Audiobooks"),
        )

        val sanitized = sanitizeHomeGenres(raw)

        assertEquals(
            listOf("all", "music", SYNTHETIC_PODCASTS_GENRE_ID, "moods"),
            sanitized.map { it.id }
        )
        assertTrue(isPodcastGenre(sanitized[2]))
    }

    @Test
    fun `sanitizeHomeGenres keeps empty list empty`() {
        assertTrue(sanitizeHomeGenres(emptyList()).isEmpty())
    }

    @Test
    fun `isAllHomeGenre detects All tab by id, name, or first position`() {
        assertTrue(isAllHomeGenre(MetadataBrowseGenre("home", "All"), index = 2))
        assertTrue(isAllHomeGenre(MetadataBrowseGenre("all", "Featured"), index = 1))
        assertTrue(isAllHomeGenre(MetadataBrowseGenre("featured", "Featured"), index = 0))
        assertFalse(isAllHomeGenre(MetadataBrowseGenre("music", "Music"), index = 1))
        assertFalse(isAllHomeGenre(null, index = 0))
    }
}
