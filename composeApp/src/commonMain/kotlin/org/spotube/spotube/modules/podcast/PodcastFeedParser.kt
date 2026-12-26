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

import okio.ByteString.Companion.encodeUtf8
import org.spotube.spotube.core.ui.misc.cleanDisplayText

/**
 * Pure Kotlin Multiplatform RSS 2.0 podcast parser with zero extra XML dependencies.
 * Handles CDATA sections, namespace-prefixed tags (`itunes:*`, `content:encoded`),
 * quoted attributes, HTML-escaped descriptions, and common `itunes:duration` formats.
 */
object PodcastFeedParser {
    private val CHANNEL_REGEX = Regex("(?is)<channel\\b[^>]*>(.*)</channel>")
    private val ITEM_REGEX = Regex("(?is)<item\\b[^>]*>(.*?)</item>")
    private val CDATA_REGEX = Regex("(?is)^\\s*<!\\[CDATA\\[(.*?)]]>\\s*$")
    private val ENCLOSURE_REGEX = Regex("(?is)<enclosure\\b([^>]*)/?>")
    private val IMAGE_TAG_REGEX = Regex("(?is)<image\\b[^>]*>(.*?)</image>")
    private val ITUNES_IMAGE_REGEX = Regex("(?is)<itunes:image\\b([^>]*)/?>")
    private val ITUNES_CATEGORY_REGEX = Regex("(?is)<itunes:category\\b([^>]*)/?>")
    private val PUB_DATE_SHORT_REGEX = Regex("^\\s*(?:[A-Za-z]{3},\\s*)?(\\d{1,2}\\s+[A-Za-z]{3}\\s+\\d{4})")

    private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac")

    fun parse(feedUrl: String, xml: String, fallbackShow: PodcastShow? = null): PodcastFeed {
        val trimmedFeedUrl = feedUrl.trim()
        val channelBody = CHANNEL_REGEX.find(xml)?.groupValues?.get(1) ?: xml
        val headerOnly = ITEM_REGEX.replace(channelBody, "")

        val showTitle = extractText(headerOnly, "title")
            ?: fallbackShow?.title
            ?: trimmedFeedUrl
        val showAuthor = extractText(headerOnly, "itunes:author")
            ?: extractText(headerOnly, "author")
            ?: extractText(headerOnly, "dc:creator")
            ?: fallbackShow?.author
            ?: ""
        val showDescription = extractText(headerOnly, "itunes:summary")
            ?: extractText(headerOnly, "description")
            ?: fallbackShow?.description
            ?: ""
        val showArtworkUrl = extractItunesImageHref(headerOnly)
            ?: extractLegacyImageUrl(headerOnly)
            ?: fallbackShow?.artworkUrl.orEmpty()
        val showCategory = ITUNES_CATEGORY_REGEX.find(headerOnly)
            ?.groupValues?.get(1)
            ?.let { extractAttr(it, "text") }
            ?.let(::cleanDisplayText)
            ?: fallbackShow?.category.orEmpty()

        val show = PodcastShow(
            feedUrl = trimmedFeedUrl,
            title = showTitle,
            author = showAuthor,
            description = showDescription,
            artworkUrl = showArtworkUrl.takeIf(::isSafeHttpUrl).orEmpty(),
            category = showCategory,
            subscribedAtEpochMs = fallbackShow?.subscribedAtEpochMs ?: 0L,
        )

        val seenIds = mutableSetOf<String>()
        val episodes = ITEM_REGEX.findAll(channelBody).mapNotNull { match ->
            parseEpisode(trimmedFeedUrl, show, match.groupValues[1])
        }.filter { seenIds.add(it.id) }.toList()

        return PodcastFeed(show = show, episodes = episodes)
    }

    private fun parseEpisode(feedUrl: String, show: PodcastShow, itemXml: String): PodcastEpisode? {
        val audioUrl = extractAudioEnclosureUrl(itemXml) ?: return null
        val guid = extractRawText(itemXml, "guid")
        val title = extractText(itemXml, "title") ?: return null
        val description = extractText(itemXml, "description")
            ?: extractText(itemXml, "itunes:summary")
            ?: extractText(itemXml, "content:encoded")
            ?: ""
        val rawDate = extractRawText(itemXml, "pubDate").orEmpty()
        val publishedAt = formatPubDate(rawDate)
        val durationMs = parseDurationMs(extractRawText(itemXml, "itunes:duration"))
        val episodeArt = extractItunesImageHref(itemXml)
            ?.takeIf(::isSafeHttpUrl)
            ?: show.artworkUrl
        val idSeed = "$feedUrl|${guid?.ifBlank { null } ?: audioUrl}"
        val id = idSeed.encodeUtf8().sha256().hex().take(24)

        return PodcastEpisode(
            id = id,
            feedUrl = feedUrl,
            showTitle = show.title,
            showAuthor = show.author,
            showArtworkUrl = episodeArt,
            title = title,
            description = description,
            audioUrl = audioUrl,
            publishedAt = publishedAt,
            durationMs = durationMs,
        )
    }

    private fun extractAudioEnclosureUrl(itemXml: String): String? {
        ENCLOSURE_REGEX.findAll(itemXml).forEach { match ->
            val attrs = match.groupValues[1]
            val rawUrl = extractAttr(attrs, "url")?.let(::decodeXmlEntities)?.trim() ?: return@forEach
            if (!isSafeHttpUrl(rawUrl)) return@forEach
            val mime = extractAttr(attrs, "type")?.trim()?.lowercase().orEmpty()
            if (mime.startsWith("video/") || mime.startsWith("image/")) return@forEach
            if (mime.isEmpty() || mime.startsWith("audio/") || mime == "application/octet-stream" || hasAudioExtension(rawUrl)) {
                return rawUrl
            }
        }
        return null
    }

    private fun hasAudioExtension(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    private fun extractItunesImageHref(xml: String): String? =
        ITUNES_IMAGE_REGEX.find(xml)
            ?.groupValues?.get(1)
            ?.let { extractAttr(it, "href") }
            ?.let(::decodeXmlEntities)
            ?.trim()
            ?.takeIf(::isSafeHttpUrl)

    private fun extractLegacyImageUrl(xml: String): String? {
        val block = IMAGE_TAG_REGEX.find(xml)?.groupValues?.get(1) ?: return null
        return extractRawText(block, "url")
            ?.let(::decodeXmlEntities)
            ?.trim()
            ?.takeIf(::isSafeHttpUrl)
    }

    private fun extractText(xml: String, tag: String): String? =
        extractRawText(xml, tag)
            ?.let(::cleanDisplayText)
            ?.takeIf { it.isNotEmpty() }

    private fun extractRawText(xml: String, tag: String): String? {
        val escaped = Regex.escape(tag)
        val pattern = Regex("(?is)<$escaped\\b[^>]*>(.*?)</$escaped>")
        val raw = pattern.find(xml)?.groupValues?.get(1) ?: return null
        val unwrapped = CDATA_REGEX.find(raw)?.groupValues?.get(1) ?: decodeXmlEntities(raw)
        return unwrapped.trim().takeIf { it.isNotEmpty() }
    }

    private fun extractAttr(attributes: String, name: String): String? {
        val escaped = Regex.escape(name)
        val pattern = Regex("(?is)\\b$escaped\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
        val match = pattern.find(attributes) ?: return null
        return match.groupValues[1].ifEmpty { match.groupValues[2] }.trim().takeIf { it.isNotEmpty() }
    }

    private fun decodeXmlEntities(raw: String): String =
        raw.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")

    internal fun parseDurationMs(raw: String?): Long {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0L
        if (!trimmed.contains(':')) {
            val seconds = trimmed.toLongOrNull() ?: return 0L
            return seconds.coerceAtLeast(0L) * 1000L
        }
        val parts = trimmed.split(':').map { it.trim().toLongOrNull() ?: return 0L }
        val totalSeconds = when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> return 0L
        }
        return totalSeconds.coerceAtLeast(0L) * 1000L
    }

    private fun formatPubDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return PUB_DATE_SHORT_REGEX.find(trimmed)?.groupValues?.get(1) ?: trimmed.take(24)
    }
}
