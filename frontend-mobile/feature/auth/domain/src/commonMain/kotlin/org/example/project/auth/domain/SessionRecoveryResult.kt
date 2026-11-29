package org.example.project.auth.domain

sealed class SessionRecoveryResult {
    data object Ready : SessionRecoveryResult()
    data object SignInRequired : SessionRecoveryResult()
    data class Failed(val error: SessionRecoveryError) : SessionRecoveryResult()
}
