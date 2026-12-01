package org.example.project.auth.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.example.project.auth.domain.*
import kotlin.test.*

class DefaultSessionRecoveryRepositoryTest {
    private fun sessions(refresh: suspend () -> SessionTokens?) = object : SessionRepository {
        override suspend fun refresh() = refresh.invoke()
        override suspend fun login(email: String, password: String): SessionTokens = error("not used")
        override suspend fun logout(): Boolean = error("Recovery must not logout")
    }

    @Test fun validAndAbsentSessionsHaveDistinctResults() = runTest {
        assertEquals(SessionRecoveryResult.Ready,
            DefaultSessionRecoveryRepository(sessions { SessionTokens("access", "refresh", 900) }).restore())
        assertEquals(SessionRecoveryResult.SignInRequired,
            DefaultSessionRecoveryRepository(sessions { null }).restore())
    }

    @Test fun errorsAreTypedAndOnlyUnauthorizedRequiresSignIn() = runTest {
        val cases = listOf(
            AuthException.Unauthorized() to SessionRecoveryResult.SignInRequired,
            AuthException.Unavailable() to SessionRecoveryResult.Failed(SessionRecoveryError.SERVICE_UNAVAILABLE),
            AuthException.Unavailable(reason = AuthUnavailableReason.OFFLINE) to SessionRecoveryResult.Failed(SessionRecoveryError.OFFLINE),
            AuthException.Unavailable(reason = AuthUnavailableReason.TIMEOUT) to SessionRecoveryResult.Failed(SessionRecoveryError.TIMEOUT),
            AuthException.Unavailable(reason = AuthUnavailableReason.CONNECTION) to SessionRecoveryResult.Failed(SessionRecoveryError.CONNECTION),
            AuthException.LocalSessionNotCleared(IllegalStateException()) to SessionRecoveryResult.Failed(SessionRecoveryError.LOCAL_STORAGE),
            AuthException.LocalSessionStorage(IllegalStateException()) to SessionRecoveryResult.Failed(SessionRecoveryError.LOCAL_STORAGE),
            IllegalStateException("private details") to SessionRecoveryResult.Failed(SessionRecoveryError.UNEXPECTED),
        )
        for ((error, expected) in cases) {
            assertEquals(expected, DefaultSessionRecoveryRepository(sessions { throw error }).restore())
        }
    }

    @Test fun retryMakesNewAttemptWithoutClearingSession() = runTest {
        var attempt = 0
        val repository = DefaultSessionRecoveryRepository(sessions {
            attempt++
            if (attempt == 1) throw AuthException.Unavailable()
            SessionTokens("access", "refresh", 900)
        })
        assertEquals(SessionRecoveryResult.Failed(SessionRecoveryError.SERVICE_UNAVAILABLE), repository.restore())
        assertEquals(SessionRecoveryResult.Ready, repository.restore())
        assertEquals(2, attempt)
    }

    @Test fun cancellationRemainsCancellation(): Unit = runTest {
        assertFailsWith<CancellationException> {
            DefaultSessionRecoveryRepository(sessions { throw CancellationException() }).restore()
        }
    }
}
