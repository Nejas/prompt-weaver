package org.example.project.auth.data

import org.example.project.network.NetworkErrorClassifier
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.example.project.auth.domain.AuthException
import org.example.project.auth.domain.SessionTokens
import org.example.project.auth.domain.TokenStore
import org.example.project.auth.domain.RegisteredUser
import org.example.project.auth.domain.Registration
import org.example.project.auth.domain.AuthRepository
import org.example.project.auth.domain.SessionRepository

/** Serializes session changes so rotating refresh tokens cannot be used concurrently. */
class SessionClient(
    private val client: HttpClient,
    private val store: TokenStore,
    private val ioDispatcher: CoroutineDispatcher,
    private val errors: NetworkErrorClassifier = NetworkErrorClassifier(),
) : AuthRepository, SessionRepository {
    private val mutex = Mutex()

    override suspend fun register(registration: Registration): RegisteredUser = withContext(ioDispatcher) {
        mutex.withLock {
        try {
            val response = client.post("api/v1/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(RegistrationRequestDto.from(registration))
            }
            errors.checkRegistrationStatus(response.status.value)
            val result = response.body<RegisteredUserDto>()
            val tokens = result.tokens()
            try {
                store.write(tokens)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                throw AuthException.RegistrationSessionNotSaved(error)
            }
            result.toDomain()
        } catch (error: Exception) {
            throw errors.authException(error)
        }
        }
    }

    override suspend fun login(email: String, password: String): SessionTokens = withContext(ioDispatcher) {
        mutex.withLock {
            val tokens = requestTokens("api/v1/auth/login", LoginRequest(email.trim(), password))
            localSession { store.write(tokens) }
            tokens
        }
    }

    override suspend fun refresh(): SessionTokens? = withContext(ioDispatcher) {
        mutex.withLock {
            val old = localSession { store.read() } ?: return@withLock null
            try {
                val tokens = requestTokens("api/v1/auth/refresh", RefreshRequest(old.refreshToken))
                withContext(NonCancellable) { localSession { store.write(tokens) } }
                tokens
            } catch (error: AuthException.Unauthorized) {
                withContext(NonCancellable) { localSession { store.clear() } }
                throw error
            }
        }
    }

    /** Returns false when local logout succeeded but server revocation could not be confirmed. */
    override suspend fun logout(): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                val old = store.read()
                if (old == null) true else {
                    val response = client.post("api/v1/auth/logout") {
                        contentType(ContentType.Application.Json)
                        setBody(RefreshRequest(old.refreshToken))
                    }
                    response.status.isSuccess()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            } finally {
                withContext(NonCancellable) {
                    try { store.clear() }
                    catch (error: Exception) { throw AuthException.LocalSessionNotCleared(error) }
                }
            }
        }
    }

    private suspend fun <T> localSession(block: suspend () -> T): T = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        throw AuthException.LocalSessionStorage(error)
    }

    private suspend inline fun <reified T : Any> requestTokens(path: String, body: T): SessionTokens {
        try {
            val response = client.post(path) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            errors.checkSessionStatus(response.status.value)
            return response.body<TokenDto>().toDomain()
        } catch (error: Exception) {
            throw errors.authException(error)
        }
    }
}
