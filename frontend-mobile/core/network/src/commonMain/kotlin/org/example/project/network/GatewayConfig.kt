package org.example.project.network

import io.ktor.http.URLProtocol
import io.ktor.http.Url

/** Адрес Gateway и сетевая политика задаются при создании зависимостей приложения. */
data class GatewayConfig(
    val baseUrl: String,
    val allowCleartext: Boolean = false,
    val enableDebugLogging: Boolean = false,
) {
    init {
        val parsed = runCatching { Url(baseUrl) }.getOrElse {
            throw IllegalArgumentException("Invalid gatewayBaseUrl", it)
        }
        require(parsed.host.isNotBlank()) { "gatewayBaseUrl must include a host" }
        val isHttps = parsed.protocol == URLProtocol.HTTPS
        val isHttp = parsed.protocol == URLProtocol.HTTP
        require(isHttps || (allowCleartext && isHttp)) {
            "Insecure gatewayBaseUrl scheme '${parsed.protocol.name}' is not allowed; use https://"
        }
    }
}
