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

package org.spotube.spotube.core.newpipe

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CallCancellationTokenTest {

    private val client = OkHttpClient()

    private fun newCall(url: String = "https://example.com"): Call =
        client.newCall(Request.Builder().url(url).build())

    @Test
    fun `cancel aborts all currently registered calls`() {
        val token = CallCancellationToken()
        val call1 = newCall("https://example.com/1")
        val call2 = newCall("https://example.com/2")

        token.register(call1)
        token.register(call2)
        assertFalse(call1.isCanceled())
        assertFalse(call2.isCanceled())

        token.cancel()

        assertTrue(token.isCancelled)
        assertTrue(call1.isCanceled())
        assertTrue(call2.isCanceled())
    }

    @Test
    fun `registering after cancel immediately cancels the call`() {
        val token = CallCancellationToken()
        val call = newCall()

        token.cancel()
        token.register(call)

        assertTrue(call.isCanceled())
    }

    @Test
    fun `unregistered call is not cancelled when token cancels`() {
        val token = CallCancellationToken()
        val call = newCall()

        token.register(call)
        token.unregister(call)
        token.cancel()

        assertFalse(call.isCanceled())
    }

    @Test
    fun `withCancellationToken restores thread local even when block throws`() {
        val outer = CallCancellationToken()
        val inner = CallCancellationToken()

        val threw = runCatching {
            NewPipeDownloader.withCancellationToken(outer) {
                runCatching {
                    NewPipeDownloader.withCancellationToken(inner) {
                        error("boom")
                    }
                }
                assertFalse(outer.isCancelled)
                // Inner failure did not cancel outer; throw out of outer too.
                throw IllegalStateException("outer boom")
            }
        }.isFailure

        assertTrue(threw)
        assertFalse(newCall().isCanceled())
    }
}
