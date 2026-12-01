package org.example.project.network

import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLErrorNotConnectedToInternet
import platform.Foundation.NSURLErrorTimedOut

internal actual fun platformNetworkFailure(error: Throwable): NetworkFailure.Kind? {
    val origin = (error as? DarwinHttpRequestException)?.origin ?: return null
    if (origin.domain != NSURLErrorDomain) return null
    return when (origin.code) {
        NSURLErrorNotConnectedToInternet.toLong() -> NetworkFailure.Kind.OFFLINE
        NSURLErrorTimedOut.toLong() -> NetworkFailure.Kind.TIMEOUT
        else -> null
    }
}
