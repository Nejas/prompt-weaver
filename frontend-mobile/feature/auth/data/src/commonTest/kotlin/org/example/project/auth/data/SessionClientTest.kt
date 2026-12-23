package org.example.project.auth.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.CompletableDeferred
import org.example.project.auth.domain.AuthException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.example.project.auth.domain.Registration
import org.example.project.auth.domain.SessionTokens
import org.example.project.auth.domain.TokenStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SessionClientTest {
    @Test
    fun cancelledRefreshFinishesSavingRotatedTokens() = runTest {
        val writing = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var saved = SessionTokens("old-access", "old-refresh", 900)
        val store = object : TokenStore {
            override suspend fun read() = saved
            override suspend fun write(tokens: SessionTokens) {
                writing.complete(Unit)
                finish.await()
                saved = tokens
            }
            override suspend fun clear() = Unit
        }
        val client = sessionClient(store = store) {
            respond("""{"access_token":"new-access","refresh_token":"new-refresh","expires_in":900,"token_type":"bearer"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val job = launch { client.refresh() }
        writing.await()
        job.cancel()
        finish.complete(Unit)
        job.join()
        assertEquals("new-refresh", saved.refreshToken)
    }

    @Test
    fun failedLocalCleanupIsReportedSeparately(): Unit = runTest {
        val store = object : TokenStore {
            override suspend fun read() = SessionTokens("access", "refresh", 900)
            override suspend fun write(tokens: SessionTokens) = Unit
            override suspend fun clear(): Unit = error("storage unavailable")
        }
        val client = sessionClient(store = store) { respond("", io.ktor.http.HttpStatusCode.ServiceUnavailable) }
        assertFailsWith<AuthException.LocalSessionNotCleared> { client.logout() }
    }

    @Test
    fun loginUsesInjectedIoDispatcher() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        var requests = 0
        val client = sessionClient(io) {
            requests++
            respond(
                """{"access_token":"access","refresh_token":"refresh","expires_in":900,"token_type":"bearer"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val job = launch(start = CoroutineStart.UNDISPATCHED) { client.login("user@example.com", "password") }
        assertEquals(0, requests)
        testScheduler.runCurrent()
        job.join()
        assertEquals(1, requests)
    }

    @Test
    fun logoutPropagatesCancellation() = runTest {
        val store = InMemoryTokenStore(SessionTokens("access", "refresh", 900))
        val client = sessionClient(store = store) { throw CancellationException("request cancelled") }

        assertFailsWith<CancellationException> { client.logout() }
        assertEquals(null, store.read())
    }

    @Test
    fun accessTokenReusesCachedTokenUntilNearExpiry() = runTest {
        var now = 1_000_000L
        val paths = mutableListOf<String>()
        val client = sessionClient(clock = { now }) { request ->
            paths += request.url.encodedPath
            val token = if (request.url.encodedPath.endsWith("/login")) "access-1" else "access-2"
            respond(
                """{"access_token":"$token","refresh_token":"refresh-${paths.size}","expires_in":900,"token_type":"bearer"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        client.login("user@example.com", "password")
        assertEquals("access-1", client.accessToken())
        now += 600_000L // 10 minutes later (still > 30s before 15m expiry)
        assertEquals("access-1", client.accessToken())
        assertEquals(listOf("/api/v1/auth/login"), paths)

        now += 275_000L // 14m35s later (within 30s leeway)
        assertEquals("access-2", client.accessToken())
        assertEquals(listOf("/api/v1/auth/login", "/api/v1/auth/refresh"), paths)
    }

    @Test
    fun refreshAfterUnauthorizedDeduplicatesConcurrentRefreshes() = runTest {
        val now = 1_000_000L
        val refreshStarted = CompletableDeferred<Unit>()
        val releaseRefresh = CompletableDeferred<Unit>()
        var refreshCalls = 0
        val store = InMemoryTokenStore(SessionTokens("stale-access", "old-refresh", 900, now + 900_000L))
        val client = sessionClient(store = store, clock = { now }) {
            refreshCalls++
            refreshStarted.complete(Unit)
            releaseRefresh.await()
            respond(
                """{"access_token":"fresh-access","refresh_token":"fresh-refresh","expires_in":900,"token_type":"bearer"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        val first = async { client.refreshAfterUnauthorized("stale-access") }
        refreshStarted.await()
        val second = async { client.refreshAfterUnauthorized("stale-access") }
        releaseRefresh.complete(Unit)

        assertEquals(listOf("fresh-access", "fresh-access"), awaitAll(first, second))
        assertEquals(1, refreshCalls)
    }

    @Test
    fun hasActiveSessionChecksLocalSessionWithoutNetworkRefresh() = runTest {
        val paths = mutableListOf<String>()
        val client = sessionClient { request ->
            paths += request.url.encodedPath
            respond(
                """{"id":"u1","first_name":"Test","last_name":"User","email":"user@example.com","access_token":"a1","refresh_token":"r1","expires_in":900,"token_type":"bearer"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }

        client.register(Registration("Test", "User", "user@example.com", "password123"))
        assertTrue(client.hasActiveSession())
        assertEquals(listOf("/api/v1/auth/register"), paths)
    }

    @Test
    fun unauthorizedRefreshClearsTokensAndEmitsSessionExpired() = runTest {
        val store = InMemoryTokenStore(SessionTokens("stale-access", "stale-refresh", 900))
        val client = sessionClient(store = store) {
            respond("", io.ktor.http.HttpStatusCode.Unauthorized)
        }
        var expiredEvents = 0
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            client.sessionExpired.collect { expiredEvents++ }
        }
        try {
            assertFailsWith<AuthException.Unauthorized> { client.refresh() }
            assertEquals(null, store.read())
            assertEquals(1, expiredEvents)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun badRequestOrForbiddenRefreshClearsTokensAndEmitsSessionExpired() = runTest {
        for (status in listOf(io.ktor.http.HttpStatusCode.BadRequest, io.ktor.http.HttpStatusCode.Forbidden)) {
            val store = InMemoryTokenStore(SessionTokens("stale-access", "stale-refresh", 900))
            val client = sessionClient(store = store) { respond("", status) }
            var expiredEvents = 0
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                client.sessionExpired.collect { expiredEvents++ }
            }
            try {
                assertFailsWith<AuthException.Unauthorized> { client.refresh() }
                assertEquals(null, store.read())
                assertEquals(1, expiredEvents)
            } finally {
                collector.cancel()
            }
        }
    }

    @Test
    fun unauthorizedRefreshStillEmitsSessionExpiredWhenClearFails() = runTest {
        val store = object : TokenStore {
            override suspend fun read() = SessionTokens("stale-access", "stale-refresh", 900)
            override suspend fun write(tokens: SessionTokens) = Unit
            override suspend fun clear(): Unit = error("disk error")
        }
        val client = sessionClient(store = store) { respond("", io.ktor.http.HttpStatusCode.Unauthorized) }
        var expiredEvents = 0
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            client.sessionExpired.collect { expiredEvents++ }
        }
        try {
            assertFailsWith<AuthException.LocalSessionStorage> { client.refresh() }
            assertEquals(1, expiredEvents)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun zeroExpiresInIsRejected() = runTest {
        val client = sessionClient {
            respond(
                """{"access_token":"a","refresh_token":"r","expires_in":0,"token_type":"bearer"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        assertFailsWith<AuthException.Unexpected> { client.login("user@example.com", "password") }
    }

    @Test
    fun backwardClockJumpTriggersRefresh() = runTest {
        var now = 10_000_000L
        var refreshes = 0
        val client = sessionClient(clock = { now }) { request ->
            val token = if (request.url.encodedPath.endsWith("/login")) "access-1" else {
                refreshes++
                "access-2"
            }
            respond(
                """{"access_token":"$token","refresh_token":"refresh-$refreshes","expires_in":900,"token_type":"bearer"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        client.login("user@example.com", "password")
        assertEquals("access-1", client.accessToken())
        now -= 300_000L // clock shifted backwards by 5 minutes
        assertEquals("access-2", client.accessToken())
        assertEquals(1, refreshes)
    }

    @Test
    fun invalidateSessionClearsStoreAndEmitsSessionExpired() = runTest {
        val store = InMemoryTokenStore(SessionTokens("access", "refresh", 900))
        val client = sessionClient(store = store) { error("No network call expected") }
        var expiredEvents = 0
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            client.sessionExpired.collect { expiredEvents++ }
        }
        try {
            client.invalidateSession()
            testScheduler.runCurrent()
            assertEquals(null, store.read())
            assertEquals(1, expiredEvents)
        } finally {
            collector.cancel()
        }
    }

    private fun sessionClient(
        ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
        store: TokenStore = InMemoryTokenStore(),
        clock: () -> Long = { 1_000_000L },
        handler: io.ktor.client.engine.mock.MockRequestHandler,
    ) = SessionClient(
        client = HttpClient(MockEngine(handler)) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
            defaultRequest { url("http://localhost/") }
        },
        store = store,
        ioDispatcher = ioDispatcher,
        clock = clock,
    )

    private class InMemoryTokenStore(initial: SessionTokens? = null) : TokenStore {
        private var tokens = initial
        override suspend fun read() = tokens
        override suspend fun write(tokens: SessionTokens) { this.tokens = tokens }
        override suspend fun clear() { tokens = null }
    }
}
