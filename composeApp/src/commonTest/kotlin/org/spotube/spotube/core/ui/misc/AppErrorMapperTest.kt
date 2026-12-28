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

package org.spotube.spotube.core.ui.misc

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AppErrorMapperTest {
    @Test
    fun classifiesOfflineErrors() {
        val dns = AppErrorMapper.classify("java.net.UnknownHostException: Unable to resolve host \"api.example.com\"")
        assertEquals(AppErrorKind.Offline, dns.kind)
        assertEquals("You're offline", dns.title)
        assertFalse(dns.description.contains("UnknownHostException"))

        val iosOffline = AppErrorMapper.classify("NSURLErrorDomain Code=-1009")
        assertEquals(AppErrorKind.Offline, iosOffline.kind)
    }

    @Test
    fun classifiesTimeoutRateLimitAuthServerAndUnknown() {
        assertEquals(AppErrorKind.Timeout, AppErrorMapper.classify("SocketTimeoutException: Read timed out").kind)
        assertEquals(AppErrorKind.RateLimited, AppErrorMapper.classify("HTTP 429 Too Many Requests").kind)
        assertEquals(AppErrorKind.Auth, AppErrorMapper.classify("HTTP 401 Unauthorized").kind)
        assertEquals(AppErrorKind.Server, AppErrorMapper.classify("HTTP 502 Bad Gateway").kind)
        assertEquals(AppErrorKind.Unknown, AppErrorMapper.classify("Unexpected parsing glitch").kind)
    }
}
