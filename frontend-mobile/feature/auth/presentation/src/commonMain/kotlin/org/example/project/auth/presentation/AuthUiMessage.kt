package org.example.project.auth.presentation

import org.example.project.auth.domain.AuthException
import org.example.project.auth.domain.AuthUnavailableReason

sealed interface AuthUiMessage {
    data object EmptyCredentials : AuthUiMessage
    data object InvalidCredentials : AuthUiMessage
    data object ServiceUnavailable : AuthUiMessage
    data object Offline : AuthUiMessage
    data object Timeout : AuthUiMessage
    data object ConnectionFailed : AuthUiMessage
    data object LoginFailed : AuthUiMessage
    data object FirstNameRequired : AuthUiMessage
    data object LastNameRequired : AuthUiMessage
    data object InvalidEmail : AuthUiMessage
    data object PasswordTooShort : AuthUiMessage
    data object PasswordTooLong : AuthUiMessage
    data object InvalidRegistration : AuthUiMessage
    data object EmailAlreadyRegistered : AuthUiMessage
    data object RegistrationSessionNotSaved : AuthUiMessage
    data object RegistrationFailed : AuthUiMessage
    data object LogoutNotConfirmed : AuthUiMessage
    data object LogoutFailed : AuthUiMessage
}

internal fun AuthException.Unavailable.toUiMessage(): AuthUiMessage = when (reason) {
    AuthUnavailableReason.OFFLINE -> AuthUiMessage.Offline
    AuthUnavailableReason.TIMEOUT -> AuthUiMessage.Timeout
    AuthUnavailableReason.CONNECTION -> AuthUiMessage.ConnectionFailed
    AuthUnavailableReason.SERVER -> AuthUiMessage.ServiceUnavailable
}
