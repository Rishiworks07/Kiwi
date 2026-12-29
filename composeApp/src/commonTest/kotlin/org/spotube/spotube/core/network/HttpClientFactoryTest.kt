package org.spotube.spotube.core.network

import io.ktor.client.plugins.HttpTimeout
import kotlin.test.Test
import kotlin.test.assertNotNull

class HttpClientFactoryTest {
    @Test
    fun createCanOverrideHttpTimeoutWithoutThrowing() {
        val factory = HttpClientFactory()
        try {
            val derived = factory.create {
                install(HttpTimeout) {
                    connectTimeoutMillis = 10_000
                    socketTimeoutMillis = 25_000
                    requestTimeoutMillis = Long.MAX_VALUE
                }
            }
            assertNotNull(derived)
            derived.close()
        } finally {
            factory.close()
        }
    }
}
