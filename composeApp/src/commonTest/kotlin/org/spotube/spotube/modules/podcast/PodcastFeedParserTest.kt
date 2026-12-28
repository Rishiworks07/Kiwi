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

package org.spotube.spotube.modules.podcast

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PodcastFeedParserTest {
    @Test
    fun parsesChannelMetadataAndValidAudioEpisodes() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title><![CDATA[KIWI Tech Talk &amp; Friends]]></title>
                <itunes:author>Ada Lovelace</itunes:author>
                <description><![CDATA[<p>Weekly <b>audio</b> engineering notes.</p>]]></description>
                <itunes:image href="https://cdn.example.com/show.jpg?size=large&amp;v=1" />
                <itunes:category text="Technology" />
                <item>
                  <guid>ep-1</guid>
                  <title><![CDATA[Episode 1: Audio Pipelines]]></title>
                  <description><![CDATA[<p>Deep dive into <i>streaming</i>.</p><p>Part 2.</p>]]></description>
                  <pubDate>Mon, 12 Oct 2026 09:00:00 GMT</pubDate>
                  <itunes:duration>1:02:03</itunes:duration>
                  <enclosure url="https://media.example.com/ep1.mp3?token=a&amp;b=2" type="audio/mpeg" length="12345" />
                </item>
                <item>
                  <guid>ep-2</guid>
                  <title>Episode 2: Short Form</title>
                  <itunes:summary>Quick thoughts &amp; Q&amp;A</itunes:summary>
                  <itunes:duration>15:30</itunes:duration>
                  <itunes:image href='https://cdn.example.com/ep2.png' />
                  <enclosure url="https://media.example.com/ep2.m4a" type="audio/mp4" />
                </item>
                <item>
                  <guid>ep-video</guid>
                  <title>Video Only Item</title>
                  <enclosure url="https://media.example.com/video.mp4" type="video/mp4" />
                </item>
                <item>
                  <guid>ep-unsafe</guid>
                  <title>Unsafe Scheme</title>
                  <enclosure url="file:///etc/passwd" type="audio/mpeg" />
                </item>
                <item>
                  <guid>ep-1</guid>
                  <title>Duplicate GUID</title>
                  <enclosure url="https://media.example.com/ep1-dup.mp3" type="audio/mpeg" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val feed = PodcastFeedParser.parse("https://feeds.example.com/tech.xml", xml)

        assertEquals("KIWI Tech Talk & Friends", feed.show.title)
        assertEquals("Ada Lovelace", feed.show.author)
        assertEquals("Weekly audio engineering notes.", feed.show.description)
        assertEquals("https://cdn.example.com/show.jpg?size=large&v=1", feed.show.artworkUrl)
        assertEquals("Technology", feed.show.category)

        assertEquals(2, feed.episodes.size)

        val ep1 = feed.episodes[0]
        assertEquals("Episode 1: Audio Pipelines", ep1.title)
        assertEquals("Deep dive into streaming. Part 2.", ep1.description)
        assertEquals("https://media.example.com/ep1.mp3?token=a&b=2", ep1.audioUrl)
        assertEquals("12 Oct 2026", ep1.publishedAt)
        assertEquals(3_723_000L, ep1.durationMs)
        assertEquals("https://cdn.example.com/show.jpg?size=large&v=1", ep1.showArtworkUrl)

        val ep2 = feed.episodes[1]
        assertEquals("Episode 2: Short Form", ep2.title)
        assertEquals("Quick thoughts & Q&A", ep2.description)
        assertEquals(930_000L, ep2.durationMs)
        assertEquals("https://cdn.example.com/ep2.png", ep2.showArtworkUrl)

        val entry = ep1.toQueueEntry()
        assertEquals(ep1.audioUrl, entry.url)
        assertTrue(isPodcastTrackId(entry.track.id))
    }

    @Test
    fun parsesDurationsAndValidatesUrls() {
        assertEquals(45_000L, PodcastFeedParser.parseDurationMs("45"))
        assertEquals(185_000L, PodcastFeedParser.parseDurationMs("03:05"))
        assertEquals(7_322_000L, PodcastFeedParser.parseDurationMs("02:02:02"))
        assertEquals(0L, PodcastFeedParser.parseDurationMs("invalid"))
        assertEquals(0L, PodcastFeedParser.parseDurationMs(null))

        assertEquals("1h 2m", formatPodcastDuration(3_723_000L))
        assertEquals("15 min", formatPodcastDuration(930_000L))
        assertEquals("0:45", formatPodcastDuration(45_000L))
        assertEquals("", formatPodcastDuration(0L))

        assertTrue(isSafeHttpUrl("https://example.com/feed.xml"))
        assertTrue(isSafeHttpUrl("http://example.com/feed.xml"))
        assertFalse(isSafeHttpUrl("file:///tmp/feed.xml"))
        assertFalse(isSafeHttpUrl("javascript:alert(1)"))
        assertFalse(isSafeHttpUrl("https://bad host/feed.xml"))
    }

    @Test
    fun handlesMixedCdataAndNumericEntities() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title>Tech <![CDATA[&]]> Design &#8212; Weekly</title>
                <item>
                  <guid>ep-mixed</guid>
                  <title>Intro <![CDATA[A & B]]> &#x26; Out</title>
                  <description>Before <![CDATA[<p>inside &amp; raw</p>]]> after &amp; done</description>
                  <enclosure url="https://media.example.com/ep.mp3?a=1&#38;b=2" type="audio/mpeg" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val feed = PodcastFeedParser.parse("https://feeds.example.com/mixed.xml", xml)

        assertEquals("Tech & Design — Weekly", feed.show.title)
        assertEquals(1, feed.episodes.size)
        val ep = feed.episodes.single()
        assertEquals("Intro A & B & Out", ep.title)
        assertEquals("Before inside & raw after & done", ep.description)
        assertEquals("https://media.example.com/ep.mp3?a=1&b=2", ep.audioUrl)
    }
}
