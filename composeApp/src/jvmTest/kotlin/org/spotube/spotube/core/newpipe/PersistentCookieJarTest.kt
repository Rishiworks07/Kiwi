/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package org.spotube.spotube.core.newpipe

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PersistentCookieJarTest {

    @Test
    fun `persisted cookie round-trip preserves expiresAt and hostOnly`() {
        val future = System.currentTimeMillis() + 3_600_000L
        val hostOnlyCookie = Cookie.Builder()
            .name("SID")
            .value("abc")
            .hostOnlyDomain("www.youtube.com")
            .path("/")
            .expiresAt(future)
            .secure()
            .httpOnly()
            .build()

        val restoredHostOnly = assertNotNull(hostOnlyCookie.toPersistedCookie().toOkHttpCookie())
        assertEquals(future, restoredHostOnly.expiresAt)
        assertTrue(restoredHostOnly.hostOnly)
        assertTrue(restoredHostOnly.secure)
        assertTrue(restoredHostOnly.httpOnly)
        assertTrue(restoredHostOnly.matches("https://www.youtube.com/watch".toHttpUrl()))
        assertFalse(restoredHostOnly.matches("https://music.youtube.com/".toHttpUrl()))

        val domainCookie = Cookie.Builder()
            .name("SOCS")
            .value("xyz")
            .domain("youtube.com")
            .path("/")
            .expiresAt(future)
            .build()

        val restoredDomain = assertNotNull(domainCookie.toPersistedCookie().toOkHttpCookie())
        assertEquals(future, restoredDomain.expiresAt)
        assertFalse(restoredDomain.hostOnly)
        assertTrue(restoredDomain.matches("https://www.youtube.com/".toHttpUrl()))
        assertTrue(restoredDomain.matches("https://music.youtube.com/".toHttpUrl()))
    }
}
