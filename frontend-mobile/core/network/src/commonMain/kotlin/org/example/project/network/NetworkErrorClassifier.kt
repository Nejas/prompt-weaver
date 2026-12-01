package org.example.project.network

import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.ResponseException
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.serialization.ContentConvertException
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException

class NetworkErrorClassifier(private val isOffline: () -> Boolean = { false }) {
    fun classifyStatus(code: Int): HttpStatusResult = HttpStatusResult.fromCode(code)

    fun classify(error: Throwable): NetworkFailure {
        if (error is CancellationException) throw error
        if (error is ResponseException) return when (val status = classifyStatus(error.response.status.value)) {
            is HttpStatusResult.Success -> NetworkFailure(NetworkFailure.Kind.UNKNOWN, status.code)
            is HttpStatusResult.Failure -> status.toNetworkFailure()
        }
        val platform = platformNetworkFailure(error)
        if (platform == NetworkFailure.Kind.OFFLINE) return NetworkFailure(platform)
        val transport = error is IOException || error is HttpRequestTimeoutException ||
            error is ConnectTimeoutException || error is SocketTimeoutException
        val offline = if (transport) try {
            isOffline()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        } else false
        if (offline) {
            return NetworkFailure(NetworkFailure.Kind.OFFLINE)
        }
        return NetworkFailure(when {
            error is HttpRequestTimeoutException || error is ConnectTimeoutException ||
                error is SocketTimeoutException || platform == NetworkFailure.Kind.TIMEOUT -> NetworkFailure.Kind.TIMEOUT
            error is SerializationException || error is ContentConvertException ||
                error is NoTransformationFoundException -> NetworkFailure.Kind.INVALID_RESPONSE
            error is IOException -> NetworkFailure.Kind.CONNECTION
            else -> NetworkFailure.Kind.UNKNOWN
        })
    }
}

internal expect fun platformNetworkFailure(error: Throwable): NetworkFailure.Kind?
