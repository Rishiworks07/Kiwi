/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

package org.spotube.spotube.core.network

import io.ktor.client.HttpClientConfig

/** Platform-specific tuning for the single shared HTTP client engine. */
internal expect fun HttpClientConfig<*>.configurePlatformHttpEngine()
