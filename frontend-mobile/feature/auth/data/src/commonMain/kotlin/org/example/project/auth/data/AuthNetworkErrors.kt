package org.example.project.auth.data

import org.example.project.auth.domain.AuthException
import org.example.project.auth.domain.AuthUnavailableReason
import org.example.project.network.NetworkErrorClassifier
import org.example.project.network.NetworkFailure
import org.example.project.network.HttpStatusResult
import org.example.project.network.toNetworkFailure

internal fun NetworkFailure.toAuthException(cause: Throwable? = null): AuthException =
    when (kind) {
        NetworkFailure.Kind.OFFLINE -> AuthException.Unavailable(cause, AuthUnavailableReason.OFFLINE)
        NetworkFailure.Kind.TIMEOUT -> AuthException.Unavailable(cause, AuthUnavailableReason.TIMEOUT)
        NetworkFailure.Kind.CONNECTION -> AuthException.Unavailable(cause, AuthUnavailableReason.CONNECTION)
        NetworkFailure.Kind.SERVER -> AuthException.Unavailable(cause, AuthUnavailableReason.SERVER)
        else -> AuthException.Unexpected(cause)
    }

internal fun NetworkErrorClassifier.authException(error: Exception): AuthException {
    if (error is AuthException) return error
    return classify(error).toAuthException(error)
}

internal fun NetworkErrorClassifier.checkRegistrationStatus(code: Int) {
    when (val status = classifyStatus(code)) {
        is HttpStatusResult.Success -> Unit
        is HttpStatusResult.ClientError -> throw when (status.code) {
            400, 422 -> AuthException.InvalidRegistration()
            409 -> AuthException.EmailAlreadyRegistered()
            else -> status.toNetworkFailure().toAuthException()
        }
        is HttpStatusResult.ServerError -> throw status.toNetworkFailure().toAuthException()
        is HttpStatusResult.UnexpectedStatus -> throw status.toNetworkFailure().toAuthException()
    }
}

internal fun NetworkErrorClassifier.checkSessionStatus(code: Int) {
    when (val status = classifyStatus(code)) {
        is HttpStatusResult.Success -> Unit
        is HttpStatusResult.ClientError -> throw when (status.code) {
            401 -> AuthException.Unauthorized()
            else -> status.toNetworkFailure().toAuthException()
        }
        is HttpStatusResult.ServerError -> throw status.toNetworkFailure().toAuthException()
        is HttpStatusResult.UnexpectedStatus -> throw status.toNetworkFailure().toAuthException()
    }
}

internal fun NetworkErrorClassifier.checkRefreshStatus(code: Int) {
    when (val status = classifyStatus(code)) {
        is HttpStatusResult.Success -> Unit
        is HttpStatusResult.ClientError -> throw when (status.code) {
            400, 401, 403 -> AuthException.Unauthorized()
            else -> status.toNetworkFailure().toAuthException()
        }
        is HttpStatusResult.ServerError -> throw status.toNetworkFailure().toAuthException()
        is HttpStatusResult.UnexpectedStatus -> throw status.toNetworkFailure().toAuthException()
    }
}
