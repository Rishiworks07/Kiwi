package org.spotube.spotube.modules.search

import org.spotube.plugin_interfaces.plugin_apis.metadata.search.MetadataSupportedSearchType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SearchTabsTest {
    @Test
    fun withoutMetadataPluginOnlyPodcastTabIsShown() {
        assertEquals(listOf(SearchTab.PODCAST), buildSearchTabs(emptyList()))
    }

    @Test
    fun withFullMetadataSupportPodcastTabSitsNearTheFront() {
        val tabs = buildSearchTabs(MetadataSupportedSearchType.entries)
        assertEquals(
            listOf(
                SearchTab.ALL,
                SearchTab.TRACK,
                SearchTab.PODCAST,
                SearchTab.PLAYLIST,
                SearchTab.ALBUM,
                SearchTab.ARTIST,
                SearchTab.USER,
            ),
            tabs
        )
    }

    @Test
    fun withPartialSupportPodcastTabIsStillIncluded() {
        val tabs = buildSearchTabs(listOf(MetadataSupportedSearchType.ALBUM))
        assertTrue(SearchTab.PODCAST in tabs)
        assertEquals(listOf(SearchTab.PODCAST, SearchTab.ALBUM), tabs)
    }
}
