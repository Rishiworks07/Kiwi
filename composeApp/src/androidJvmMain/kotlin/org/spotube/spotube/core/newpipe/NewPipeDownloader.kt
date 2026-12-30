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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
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

private const val MAX_RESPONSE_BODY_BYTES = 16L * 1024L * 1024L
private const val DEFAULT_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
private val METHODS_REQUIRING_BODY = setOf("POST", "PUT", "PATCH")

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

        val httpMethod = request.httpMethod().uppercase()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()
        val requestBody = when {
            dataToSend != null -> dataToSend.toRequestBody()
            httpMethod in METHODS_REQUIRING_BODY -> ByteArray(0).toRequestBody()
            else -> null
        }

        val requestBuilder = okhttp3.Request.Builder()
            .method(httpMethod, requestBody)
            .url(url)

        headers.forEach { (key, values) ->
            values.forEach { value -> requestBuilder.addHeader(key, value) }
        }

        if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            requestBuilder.addHeader("User-Agent", DEFAULT_USER_AGENT)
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
                val body = response.body
                val source = body.source()
                source.request(MAX_RESPONSE_BODY_BYTES + 1L)
                if (source.buffer.size > MAX_RESPONSE_BODY_BYTES) {
                    throw IOException("NewPipe response exceeded ${MAX_RESPONSE_BODY_BYTES} bytes")
                }
                val responseBody = body.string()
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

        fun clearCookies() {
            instance?.cookieJar?.clear()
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

@Serializable
internal data class PersistedCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expiresAt: Long,
    val secure: Boolean = false,
    val httpOnly: Boolean = false,
    val hostOnly: Boolean = false,
) {
    fun toOkHttpCookie(): Cookie? = runCatching {
        Cookie.Builder()
            .name(name)
            .value(value)
            .apply {
                if (hostOnly) hostOnlyDomain(domain) else domain(domain)
            }
            .path(path)
            .expiresAt(expiresAt)
            .apply {
                if (secure) secure()
                if (httpOnly) httpOnly()
            }
            .build()
    }.getOrNull()
}

internal fun Cookie.toPersistedCookie(): PersistedCookie = PersistedCookie(
    name = name,
    value = value,
    domain = domain,
    path = path,
    expiresAt = expiresAt,
    secure = secure,
    httpOnly = httpOnly,
    hostOnly = hostOnly,
)

private const val MAX_PERSISTED_COOKIES = 256
private const val COOKIE_PERSIST_DEBOUNCE_MS = 500L
private const val COOKIE_KEY_V2 = "newpipe_cookies_v2"
private const val COOKIE_KEY_LEGACY = "newpipe_cookies"

class PersistentCookieJar(private val paths: Paths) : CookieJar {
    private val lock = Any()
    // Keyed by normalized cookie domain (lowercase, without leading dot) so subdomain requests
    // (e.g. music.youtube.com) receive domain cookies set by www.youtube.com.
    private val cookieStore = mutableMapOf<String, MutableList<Cookie>>()
    private val persistScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )
    private var pendingPersistJob: kotlinx.coroutines.Job? = null
    private val cookieJson = Json { ignoreUnknownKeys = true }
    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
        produceFile = { "${paths.getApplicationDataDirPath()}/kiwi_cookies.preferences_pb".toPath() }
    )
    @Volatile
    private var loaded = false
    private val loadJob = persistScope.launch { loadCookiesAsync() }

    private suspend fun loadCookiesAsync() {
        val prefs = runCatching { dataStore.data.first() }.getOrNull()
        val now = System.currentTimeMillis()
        val rawV2 = prefs?.get(stringPreferencesKey(COOKIE_KEY_V2))
        val hadLegacyOnly = rawV2 == null && prefs?.get(stringPreferencesKey(COOKIE_KEY_LEGACY)) != null
        synchronized(lock) {
            if (!rawV2.isNullOrBlank()) {
                runCatching {
                    val decoded: List<PersistedCookie> = cookieJson.decodeFromString(rawV2)
                    decoded.forEach { persisted ->
                        if (persisted.expiresAt <= now) return@forEach
                        val cookie = persisted.toOkHttpCookie() ?: return@forEach
                        val key = normalizeDomainKey(cookie.domain)
                        cookieStore.getOrPut(key) { mutableListOf() }.add(cookie)
                    }
                    pruneLocked(now)
                }.onFailure {
                    cookieStore.clear()
                }
            }
            loaded = true
        }
        // Drop legacy immortalized cookie entries (saved without Expires/Max-Age) once on upgrade.
        if (hadLegacyOnly) {
            runCatching {
                dataStore.edit { p -> p.remove(stringPreferencesKey(COOKIE_KEY_LEGACY)) }
            }
        }
    }

    private fun ensureLoaded() {
        if (loaded) return
        // Called only from OkHttp IO threads (never main thread during init).
        runBlocking { loadJob.join() }
    }

    private fun normalizeDomainKey(domain: String): String = domain.lowercase().trimStart('.')

    private fun pruneLocked(now: Long) {
        val iterator = cookieStore.entries.iterator()
        var total = 0
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.value.removeAll { it.expiresAt <= now }
            if (entry.value.isEmpty()) {
                iterator.remove()
            } else {
                total += entry.value.size
            }
        }
        if (total > MAX_PERSISTED_COOKIES) {
            val keep = cookieStore.values
                .flatten()
                .sortedByDescending { it.expiresAt }
                .take(MAX_PERSISTED_COOKIES)
            cookieStore.clear()
            keep.forEach { cookie ->
                cookieStore.getOrPut(normalizeDomainKey(cookie.domain)) { mutableListOf() }.add(cookie)
            }
        }
    }

    private fun scheduleSaveLocked(now: Long) {
        pruneLocked(now)
        val snapshot = cookieStore.values
            .flatten()
            .filter { it.persistent && it.expiresAt > now }
            .map { it.toPersistedCookie() }
        val snapshotJson = cookieJson.encodeToString(snapshot)
        // Hold lock across cancel+launch so an older thread can never cancel a newer write.
        pendingPersistJob?.cancel()
        pendingPersistJob = persistScope.launch {
            delay(COOKIE_PERSIST_DEBOUNCE_MS)
            runCatching {
                dataStore.edit { prefs ->
                    prefs.remove(stringPreferencesKey(COOKIE_KEY_LEGACY))
                    prefs[stringPreferencesKey(COOKIE_KEY_V2)] = snapshotJson
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            // Prevent an in-flight cold-start disk read from repopulating cookies after clear().
            loadJob.cancel()
            loaded = true
            cookieStore.clear()
            pendingPersistJob?.cancel()
            pendingPersistJob = persistScope.launch {
                runCatching {
                    dataStore.edit { prefs ->
                        prefs.remove(stringPreferencesKey(COOKIE_KEY_LEGACY))
                        prefs.remove(stringPreferencesKey(COOKIE_KEY_V2))
                    }
                }
            }
        }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        ensureLoaded()
        val now = System.currentTimeMillis()
        synchronized(lock) {
            for (newCookie in cookies) {
                val key = normalizeDomainKey(newCookie.domain)
                val bucket = cookieStore.getOrPut(key) { mutableListOf() }
                val existingIndex = bucket.indexOfFirst {
                    it.name == newCookie.name &&
                        it.domain.equals(newCookie.domain, ignoreCase = true) &&
                        it.path == newCookie.path &&
                        it.hostOnly == newCookie.hostOnly
                }
                if (newCookie.expiresAt <= now) {
                    if (existingIndex >= 0) bucket.removeAt(existingIndex)
                } else if (existingIndex >= 0) {
                    bucket[existingIndex] = newCookie
                } else {
                    bucket.add(newCookie)
                }
            }
            scheduleSaveLocked(now)
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        ensureLoaded()
        val host = url.host.lowercase()
        val now = System.currentTimeMillis()
        return synchronized(lock) {
            cookieStore.entries.asSequence()
                .filter { (domain, _) -> host == domain || host.endsWith(".$domain") }
                .flatMap { (_, cookies) -> cookies.asSequence() }
                .filter { cookie -> cookie.expiresAt > now && cookie.matches(url) }
                .toList()
        }
    }
}
