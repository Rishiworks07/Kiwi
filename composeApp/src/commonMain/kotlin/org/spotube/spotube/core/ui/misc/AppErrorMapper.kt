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

enum class AppErrorKind {
    Offline,
    Timeout,
    RateLimited,
    Server,
    Auth,
    Unknown,
}

data class FriendlyErrorMessage(
    val kind: AppErrorKind,
    val title: String,
    val description: String,
)

/**
 * Classifies raw network/plugin/runtime errors into clear, user-friendly messages so screens
 * never expose raw stack traces or "We're Truly Sorry" for everyday connectivity hiccups.
 */
object AppErrorMapper {
    fun classify(rawMessage: String?): FriendlyErrorMessage {
        val message = rawMessage.orEmpty().lowercase()
        return when {
            isOffline(message) -> FriendlyErrorMessage(
                kind = AppErrorKind.Offline,
                title = "You're offline",
                description = "Check your internet connection and try again. Downloaded and local music are still available."
            )
            isTimeout(message) -> FriendlyErrorMessage(
                kind = AppErrorKind.Timeout,
                title = "Connection timed out",
                description = "The server took too long to respond. Please check your connection and try again."
            )
            isRateLimited(message) -> FriendlyErrorMessage(
                kind = AppErrorKind.RateLimited,
                title = "Too many requests",
                description = "Please wait a moment and try again."
            )
            isAuthError(message) -> FriendlyErrorMessage(
                kind = AppErrorKind.Auth,
                title = "Sign-in needed",
                description = "Your session may have expired. Try signing in again or refreshing."
            )
            isServerError(message) -> FriendlyErrorMessage(
                kind = AppErrorKind.Server,
                title = "Service temporarily unavailable",
                description = "The server ran into a problem. Please try again in a moment."
            )
            else -> FriendlyErrorMessage(
                kind = AppErrorKind.Unknown,
                title = "Couldn't load this",
                description = "Something went wrong while loading. Please try again."
            )
        }
    }

    fun friendlySummary(error: Throwable?): String =
        classify(error?.message ?: error?.toString()).title

    fun friendlySummary(rawMessage: String?): String =
        classify(rawMessage).let { "${it.title}. ${it.description}" }

    private fun isOffline(m: String): Boolean =
        "unknownhostexception" in m ||
            "unresolvedaddress" in m ||
            "unable to resolve host" in m ||
            "no address associated" in m ||
            "network is unreachable" in m ||
            "connection refused" in m ||
            "connection reset" in m ||
            "no route to host" in m ||
            "not connected to the internet" in m ||
            "failed to connect" in m ||
            "offline" in m ||
            "enetunreach" in m ||
            "econnrefused" in m ||
            "nsurlerrordomain code=-1009" in m

    private fun isTimeout(m: String): Boolean =
        "timeout" in m ||
            "timed out" in m ||
            "sockettimeoutexception" in m ||
            "httprequesttimeoutexception" in m ||
            "connecttimeoutexception" in m ||
            "nsurlerrordomain code=-1001" in m

    private fun isRateLimited(m: String): Boolean =
        "429" in m ||
            "too many requests" in m ||
            "rate limit" in m

    private fun isAuthError(m: String): Boolean =
        "401" in m ||
            "403" in m ||
            "unauthorized" in m ||
            "forbidden" in m ||
            "not logged in" in m ||
            "authentication" in m

    private fun isServerError(m: String): Boolean =
        Regex("\\b50[0-9]\\b").containsMatchIn(m) ||
            "bad gateway" in m ||
            "service unavailable" in m ||
            "internal server error" in m
}
