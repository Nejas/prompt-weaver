package org.example.project.auth.data

import kotlinx.coroutines.CancellationException
import org.example.project.auth.domain.AuthException
import org.example.project.auth.domain.SessionRepository
import org.example.project.auth.domain.SessionRecoveryError
import org.example.project.auth.domain.SessionRecoveryRepository
import org.example.project.auth.domain.SessionRecoveryResult

class DefaultSessionRecoveryRepository(private val sessions: SessionRepository) : SessionRecoveryRepository {
    override suspend fun restore(): SessionRecoveryResult = try {
        if (sessions.accessToken() == null) SessionRecoveryResult.SignInRequired else SessionRecoveryResult.Ready
    } catch (error: CancellationException) {
        throw error
    } catch (_: AuthException.Unauthorized) {
        SessionRecoveryResult.SignInRequired
    } catch (error: AuthException.Unavailable) {
        SessionRecoveryResult.Failed(when (error.reason) {
            org.example.project.auth.domain.AuthUnavailableReason.OFFLINE -> SessionRecoveryError.OFFLINE
            org.example.project.auth.domain.AuthUnavailableReason.TIMEOUT -> SessionRecoveryError.TIMEOUT
            org.example.project.auth.domain.AuthUnavailableReason.CONNECTION -> SessionRecoveryError.CONNECTION
            org.example.project.auth.domain.AuthUnavailableReason.SERVER -> SessionRecoveryError.SERVICE_UNAVAILABLE
        })
    } catch (_: AuthException.LocalSessionNotCleared) {
        SessionRecoveryResult.Failed(SessionRecoveryError.LOCAL_STORAGE)
    } catch (_: AuthException.LocalSessionStorage) {
        SessionRecoveryResult.Failed(SessionRecoveryError.LOCAL_STORAGE)
    } catch (_: Exception) {
        SessionRecoveryResult.Failed(SessionRecoveryError.UNEXPECTED)
    }
}
