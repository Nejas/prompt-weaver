package org.example.project.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpSend
import io.ktor.client.plugins.plugin
import io.ktor.http.Url
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

fun createHttpClient(config: GatewayConfig): HttpClient =
    HttpClient { configureGatewayClient(config) }.attachLogging(config)

internal fun createHttpClient(config: GatewayConfig, engine: HttpClientEngine): HttpClient =
    HttpClient(engine) { configureGatewayClient(config) }.attachLogging(config)

private fun HttpClientConfig<*>.configureGatewayClient(config: GatewayConfig) {
    followRedirects = false
    defaultRequest { url(config.baseUrl) }
    install(HttpTimeout) {
        connectTimeoutMillis = 5_000
        requestTimeoutMillis = 15_000
        socketTimeoutMillis = 15_000
    }
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true })
    }
    install(HttpSend)
}

private fun HttpClient.attachLogging(config: GatewayConfig): HttpClient = apply {
    if (!config.enableDebugLogging) return@apply
    plugin(HttpSend).intercept { request ->
        val path = safeLogPath(request.url.build())
        NetworkLog.debug("→ ${request.method.value} $path")
        try {
            execute(request).also { call ->
                NetworkLog.debug("← ${call.response.status.value} ${request.method.value} $path")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            NetworkLog.error("× ${request.method.value} $path: network request failed")
            throw error
        }
    }
}

internal fun safeLogPath(url: Url): String = url.encodedPath
