package org.example.project.auth.data

import org.example.project.network.NetworkErrorClassifier
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.util.date.getTimeMillis
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    private val clock: () -> Long = ::getTimeMillis,
) : AuthRepository, SessionRepository {
    private val mutex = Mutex()
    /** Only short-lived access token metadata is cached in RAM; refresh tokens stay in [TokenStore]. */
    private var cachedAccess: CachedAccessToken? = null
    private val mutableSessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpired: SharedFlow<Unit> = mutableSessionExpired.asSharedFlow()

    private class CachedAccessToken(
        val accessToken: String,
        val expiresIn: Int,
        val expiresAtEpochMillis: Long?,
    ) {
        fun isExpiringSoon(nowEpochMillis: Long): Boolean =
            SessionTokens(accessToken, "", expiresIn, expiresAtEpochMillis).isExpiringSoon(nowEpochMillis)
    }

    private fun SessionTokens.toCachedAccess() =
        CachedAccessToken(accessToken, expiresIn, expiresAtEpochMillis)

    override suspend fun register(registration: Registration): RegisteredUser = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                val requestStartedAt = clock()
                val response = client.post("api/v1/auth/register") {
                    contentType(ContentType.Application.Json)
                    setBody(RegistrationRequestDto.from(registration))
                }
                errors.checkRegistrationStatus(response.status.value)
                val result = response.body<RegisteredUserDto>()
                val tokens = result.tokens(requestStartedAt)
                try {
                    withContext(NonCancellable) {
                        store.write(tokens)
                        cachedAccess = tokens.toCachedAccess()
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    cachedAccess = null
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
            val tokens = requestTokens(
                path = "api/v1/auth/login",
                body = LoginRequest(email.trim(), password),
                checkStatus = errors::checkSessionStatus,
            )
            withContext(NonCancellable) {
                localSession { store.write(tokens) }
                cachedAccess = tokens.toCachedAccess()
            }
            tokens
        }
    }

    override suspend fun accessToken(): String? = withContext(ioDispatcher) {
        mutex.withLock {
            val now = clock()
            val cached = cachedAccess
            if (cached != null && !cached.isExpiringSoon(now)) {
                return@withLock cached.accessToken
            }
            val stored = localSession { store.read() } ?: run {
                cachedAccess = null
                return@withLock null
            }
            if (!stored.isExpiringSoon(now)) {
                cachedAccess = stored.toCachedAccess()
                return@withLock stored.accessToken
            }
            refreshLocked(stored.refreshToken).accessToken
        }
    }

    override suspend fun refreshAfterUnauthorized(failedAccessToken: String): String? = withContext(ioDispatcher) {
        mutex.withLock {
            val now = clock()
            val cached = cachedAccess
            if (cached != null && cached.accessToken != failedAccessToken && !cached.isExpiringSoon(now)) {
                return@withLock cached.accessToken
            }
            val stored = localSession { store.read() } ?: run {
                cachedAccess = null
                return@withLock null
            }
            if (stored.accessToken != failedAccessToken && !stored.isExpiringSoon(now)) {
                cachedAccess = stored.toCachedAccess()
                return@withLock stored.accessToken
            }
            refreshLocked(stored.refreshToken).accessToken
        }
    }

    override suspend fun hasActiveSession(): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            cachedAccess != null || localSession { store.read() }?.also { cachedAccess = it.toCachedAccess() } != null
        }
    }

    override suspend fun refresh(): SessionTokens? = withContext(ioDispatcher) {
        mutex.withLock {
            val stored = localSession { store.read() } ?: run {
                cachedAccess = null
                return@withLock null
            }
            refreshLocked(stored.refreshToken)
        }
    }

    override suspend fun invalidateSession(): Unit = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                withContext(NonCancellable) {
                    cachedAccess = null
                    runCatching { store.clear() }
                }
            } finally {
                mutableSessionExpired.tryEmit(Unit)
            }
        }
    }

    /** Returns false when local logout succeeded but server revocation could not be confirmed. */
    override suspend fun logout(): Boolean = withContext(ioDispatcher) {
        mutex.withLock {
            try {
                val old = localSession { store.read() }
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
                    cachedAccess = null
                    try { store.clear() }
                    catch (error: Exception) { throw AuthException.LocalSessionNotCleared(error) }
                }
            }
        }
    }

    private suspend fun refreshLocked(refreshToken: String): SessionTokens {
        try {
            val tokens = requestTokens(
                path = "api/v1/auth/refresh",
                body = RefreshRequest(refreshToken),
                checkStatus = errors::checkRefreshStatus,
            )
            withContext(NonCancellable) {
                localSession { store.write(tokens) }
                cachedAccess = tokens.toCachedAccess()
            }
            return tokens
        } catch (error: AuthException.Unauthorized) {
            try {
                withContext(NonCancellable) {
                    cachedAccess = null
                    localSession { store.clear() }
                }
            } finally {
                mutableSessionExpired.tryEmit(Unit)
            }
            throw error
        }
    }

    private suspend fun <T> localSession(block: suspend () -> T): T = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        throw AuthException.LocalSessionStorage(error)
    }

    private suspend inline fun <reified T : Any> requestTokens(
        path: String,
        body: T,
        checkStatus: (Int) -> Unit,
    ): SessionTokens {
        try {
            val requestStartedAt = clock()
            val response = client.post(path) {
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            checkStatus(response.status.value)
            return response.body<TokenDto>().toDomain(requestStartedAt)
        } catch (error: Exception) {
            throw errors.authException(error)
        }
    }
}
