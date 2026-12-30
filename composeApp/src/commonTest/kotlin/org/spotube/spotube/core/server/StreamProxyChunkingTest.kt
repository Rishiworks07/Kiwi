/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package org.spotube.spotube.core.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StreamProxyChunkingTest {

    @Test
    fun `parseContentRangeInfo parses valid bounds and rejects malformed or out-of-range values`() {
        assertEquals(ContentRangeInfo(0L, 262_143L, 1_500_000L), parseContentRangeInfo("bytes 0-262143/1500000"))
        assertEquals(ContentRangeInfo(262_144L, 1_310_719L, 2_000_000L), parseContentRangeInfo("BYTES 262144-1310719/2000000"))
        assertNull(parseContentRangeInfo(null))
        assertNull(parseContentRangeInfo("bytes */1000"))
        assertNull(parseContentRangeInfo("bytes 500-100/1000"))
        assertNull(parseContentRangeInfo("bytes 0-1000/1000"))
        assertNull(parseContentRangeInfo("items 0-10/20"))
    }

    @Test
    fun `parseOpenEndedRangeStart chunks open-ended GETs and skips bounded or suffix probes`() {
        assertEquals(0L, parseOpenEndedRangeStart(null))
        assertEquals(0L, parseOpenEndedRangeStart(""))
        assertEquals(0L, parseOpenEndedRangeStart("bytes=0-"))
        assertEquals(0L, parseOpenEndedRangeStart("BYTES = 0- "))
        assertEquals(4096L, parseOpenEndedRangeStart("bytes=4096-"))
        assertNull(parseOpenEndedRangeStart("bytes=0-1"))
        assertNull(parseOpenEndedRangeStart("bytes=0-0"))
        assertNull(parseOpenEndedRangeStart("bytes=100-500"))
        assertNull(parseOpenEndedRangeStart("bytes=-500"))
        assertNull(parseOpenEndedRangeStart("bytes=0-10,20-30"))
    }

    @Test
    fun `nextChunkEnd uses 256 KB first chunk then 1 MB chunks clamped to file end`() {
        val total = 2L * 1024L * 1024L + 17L
        assertEquals(FIRST_CHUNK_BYTES - 1L, nextChunkEnd(0L, total, isFirstChunk = true))
        assertEquals(FIRST_CHUNK_BYTES + NEXT_CHUNK_BYTES - 1L, nextChunkEnd(FIRST_CHUNK_BYTES, total, isFirstChunk = false))
        assertEquals(total - 1L, nextChunkEnd(FIRST_CHUNK_BYTES + NEXT_CHUNK_BYTES, total, isFirstChunk = false))
        assertEquals(999L, nextChunkEnd(0L, 1_000L, isFirstChunk = true))
    }

    @Test
    fun `wholeFileRangeTotal only matches full byte 0 to EOF responses`() {
        assertEquals(1_000L, wholeFileRangeTotal("bytes 0-999/1000"))
        assertNull(wholeFileRangeTotal("bytes 0-500/1000"))
        assertNull(wholeFileRangeTotal("bytes 1-999/1000"))
        assertNull(wholeFileRangeTotal(null))
    }
}
