/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package org.spotube.spotube.core.network

import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.okhttp.OkHttpConfig
import okhttp3.Dispatcher

internal actual fun HttpClientConfig<*>.configurePlatformHttpEngine() {
    engine {
        if (this is OkHttpConfig) {
            config {
                dispatcher(
                    Dispatcher().apply {
                        maxRequests = 64
                        maxRequestsPerHost = 12
                    }
                )
            }
        }
    }
}
