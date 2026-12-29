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

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import org.spotube.spotube.core.paths.Paths
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okio.Path.Companion.toPath
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Tracks synchronous OkHttp [Call]s issued inside a NewPipe extractor invocation so coroutine
 * cancellation can immediately abort in-flight requests instead of leaving sockets blocked.
 */
class CallCancellationToken {
    private val lock = Any()
    private val activeCalls = mutableSetOf<Call>()

    @Volatile
    var isCancelled: Boolean = false
        private set

    fun register(call: Call) {
        val shouldCancel = synchronized(lock) {
            if (isCancelled) {
                true
            } else {
                activeCalls.add(call)
                false
            }
        }
        if (shouldCancel) {
            call.cancel()
        }
    }

    fun unregister(call: Call) {
        synchronized(lock) {
            activeCalls.remove(call)
        }
    }

    fun cancel() {
        val toCancel = synchronized(lock) {
            if (isCancelled) return
            isCancelled = true
            activeCalls.toList().also { activeCalls.clear() }
        }
        toCancel.forEach { it.cancel() }
    }
}

class NewPipeDownloader(private val cookieJar: PersistentCookieJar) : Downloader() {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 12
            }
        )
        .cookieJar(cookieJar)
        .build()

    override fun execute(request: Request): Response {
        val token = activeToken.get()
        if (token?.isCancelled == true) {
            throw IOException("NewPipe request cancelled")
        }

        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requestBuilder = okhttp3.Request.Builder()
            .method(httpMethod, dataToSend?.toRequestBody())
            .url(url)

        headers.forEach { (key, values) ->
            values.forEach { value -> requestBuilder.addHeader(key, value) }
        }

        if (!headers.containsKey("User-Agent") && !headers.containsKey("user-agent")) {
            requestBuilder.addHeader(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
            )
        }

        val call = client.newCall(requestBuilder.build())
        token?.register(call)
        if (token?.isCancelled == true) {
            token.unregister(call)
            call.cancel()
            throw IOException("NewPipe request cancelled")
        }

        return try {
            call.execute().use { response ->
                val responseBody = response.body.string()
                val latestUrl = response.request.url.toString()

                Response(
                    response.code,
                    response.message,
                    response.headers.toMultimap(),
                    responseBody,
                    latestUrl
                )
            }
        } finally {
            token?.unregister(call)
        }
    }

    companion object {
        private var instance: NewPipeDownloader? = null
        private val activeToken = ThreadLocal<CallCancellationToken?>()

        /**
         * Runs [block] with [token] bound to the current thread so any synchronous [execute]
         * calls made by NewPipe on that thread can be cancelled immediately.
         */
        fun <T> withCancellationToken(token: CallCancellationToken, block: () -> T): T {
            val previous = activeToken.get()
            activeToken.set(token)
            return try {
                block()
            } finally {
                if (previous == null) {
                    activeToken.remove()
                } else {
                    activeToken.set(previous)
                }
            }
        }

            /**
         * Safe to call on every Activity creation: the process (and so this singleton) outlives
         * the Activity, and a second [PersistentCookieJar] would open a second DataStore on the
         * same cookies file, which DataStore rejects.
         */
        @Synchronized
        fun init(paths: Paths) {
            if (instance != null) return
            val cookieJar = PersistentCookieJar(paths)
            instance = NewPipeDownloader(cookieJar).also { NewPipe.init(it) }
        }
    }
}

class PersistentCookieJar(private val paths: Paths) : CookieJar {
    private val lock = Any()
    private val cookieStore = mutableMapOf<String, MutableList<Cookie>>()
    private val persistScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )
    private var pendingPersistJob: kotlinx.coroutines.Job? = null
    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
        produceFile = { "${paths.getApplicationDataDirPath()}/kiwi_cookies.preferences_pb".toPath() }
    )

    init {
        loadCookies()
    }

    private fun loadCookies() {
        runBlocking {
            val prefs = runCatching { dataStore.data.first() }.getOrNull() ?: return@runBlocking
            val json = prefs[stringPreferencesKey("newpipe_cookies")] ?: return@runBlocking
            synchronized(lock) {
                try {
                    val serialized: Map<String, List<String>> = Json.decodeFromString(json)
                    serialized.forEach { (host, cookieStrings) ->
                        cookieStore[host] = cookieStrings.mapNotNull { s ->
                            runCatching {
                                Cookie.parse(
                                    HttpUrl.Builder().scheme("https").host(host).build(), s
                                )
                            }.getOrNull()
                        }.toMutableList()
                    }
                } catch (_: Exception) {
                    cookieStore.clear()
                }
            }
        }
    }

    private fun scheduleSaveCookies() {
        val snapshotJson = synchronized(lock) {
            val serialized = cookieStore.mapValues { (_, cookies) ->
                cookies.map { cookie ->
                    "${cookie.name}=${cookie.value}; domain=${cookie.domain}; path=${cookie.path}; ${if (cookie.secure) "Secure" else ""}; ${if (cookie.httpOnly) "HttpOnly" else ""}"
                }
            }
            Json.encodeToString(serialized)
        }
        synchronized(lock) {
            pendingPersistJob?.cancel()
            pendingPersistJob = persistScope.launch {
                runCatching {
                    dataStore.edit { prefs ->
                        prefs[stringPreferencesKey("newpipe_cookies")] = snapshotJson
                    }
                }
            }
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val host = url.host
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val hostCookies = cookieStore.getOrPut(host) { mutableListOf() }
            for (newCookie in cookies) {
                val existingIndex =
                    hostCookies.indexOfFirst { it.name == newCookie.name && it.path == newCookie.path }
                if (existingIndex >= 0) {
                    hostCookies[existingIndex] = newCookie
                } else {
                    hostCookies.add(newCookie)
                }
            }
            hostCookies.removeAll { it.expiresAt < now }
        }
        scheduleSaveCookies()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val host = url.host
        val now = System.currentTimeMillis()
        return synchronized(lock) {
            val hostCookies = cookieStore[host] ?: return@synchronized emptyList()
            hostCookies.filter { cookie ->
                cookie.matches(url) && cookie.expiresAt >= now
            }
        }
    }
}
