package org.example.project.network

internal actual fun platformNetworkFailure(error: Throwable): NetworkFailure.Kind? =
    if (error is java.net.SocketTimeoutException) NetworkFailure.Kind.TIMEOUT else null
