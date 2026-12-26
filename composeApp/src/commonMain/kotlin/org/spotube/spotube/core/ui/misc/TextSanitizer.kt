package org.spotube.spotube.core.ui.misc

private val BLOCK_TAG_REGEX = Regex("(?i)<\\s*(?:br\\s*/?|/p|/div|/li|/h[1-6])\\s*>")
private val HTML_TAG_REGEX = Regex("<[^>]+>")
private val NUMERIC_ENTITY_REGEX = Regex("&#(x?[0-9a-fA-F]+);")
private val WHITESPACE_REGEX = Regex("\\s+")

private val NAMED_ENTITIES = mapOf(
    "amp" to "&",
    "lt" to "<",
    "gt" to ">",
    "quot" to "\"",
    "apos" to "'",
    "nbsp" to " ",
    "mdash" to "—",
    "ndash" to "–",
    "hellip" to "…",
    "rsquo" to "’",
    "lsquo" to "‘",
    "rdquo" to "”",
    "ldquo" to "“",
)

private val NAMED_ENTITY_REGEX = Regex("&([a-zA-Z]+);")

/**
 * Strips HTML markup (common in Spotify/RSS descriptions) and decodes HTML entities into
 * clean single-paragraph plain text safe for card subtitles and section headers.
 */
fun cleanDisplayText(raw: String): String {
    if (raw.isEmpty()) return ""
    val withoutTags = raw
        .replace(BLOCK_TAG_REGEX, " ")
        .replace(HTML_TAG_REGEX, "")
    val decodedNumeric = NUMERIC_ENTITY_REGEX.replace(withoutTags) { match ->
        val token = match.groupValues[1]
        val codePoint = if (token.startsWith("x", ignoreCase = true)) {
            token.substring(1).toIntOrNull(16)
        } else {
            token.toIntOrNull(10)
        }
        codePoint?.takeIf { it in 0x20..0x10FFFF }?.let(::codePointToString) ?: match.value
    }
    val decodedNamed = NAMED_ENTITY_REGEX.replace(decodedNumeric) { match ->
        NAMED_ENTITIES[match.groupValues[1].lowercase()] ?: match.value
    }
    return decodedNamed.replace(WHITESPACE_REGEX, " ").trim()
}

private fun codePointToString(codePoint: Int): String =
    if (codePoint <= 0xFFFF) {
        codePoint.toChar().toString()
    } else {
        val adjusted = codePoint - 0x10000
        val high = ((adjusted shr 10) + 0xD800).toChar()
        val low = ((adjusted and 0x3FF) + 0xDC00).toChar()
        charArrayOf(high, low).concatToString()
    }
