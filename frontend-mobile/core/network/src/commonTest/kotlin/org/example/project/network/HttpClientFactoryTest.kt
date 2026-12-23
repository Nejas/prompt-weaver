package org.example.project.network

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class HttpClientFactoryTest {
    @Test
    fun safeLogPathOmitsQueryParameters() {
        val path = safeLogPath(Url("https://gateway.example/api/v1/templates?token=secret&limit=20"))

        assertEquals("/api/v1/templates", path)
    }

    @Test
    fun gatewayConfigRejectsCleartextHttpByDefault() {
        assertFailsWith<IllegalArgumentException> {
            GatewayConfig("http://10.0.2.2:8000/")
        }
        val https = GatewayConfig("https://api.promptweaver.example/")
        assertEquals("https://api.promptweaver.example/", https.baseUrl)
    }

    @Test
    fun gatewayConfigAllowsCleartextOnlyWhenExplicitlyEnabled() {
        val debugConfig = GatewayConfig("http://10.0.2.2:8000/", allowCleartext = true)
        assertEquals("http://10.0.2.2:8000/", debugConfig.baseUrl)
    }

    @Test
    fun httpClientDoesNotFollowRedirects() = runTest {
        var requests = 0
        val engine = MockEngine {
            requests++
            respond(
                content = "",
                status = HttpStatusCode.Found,
                headers = headersOf(HttpHeaders.Location, "http://untrusted.example/steal"),
            )
        }
        val client = createHttpClient(GatewayConfig("https://api.promptweaver.example/"), engine)
        try {
            val response = client.get("api/v1/me")
            assertEquals(HttpStatusCode.Found, response.status)
            assertEquals(1, requests)
        } finally {
            client.close()
        }
    }
}
