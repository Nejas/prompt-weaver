package org.example.project.profile.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import org.example.project.profile.domain.*
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.*

class HttpProfileRepositoryTest {
    @Test fun connectionFailureIsNotAssumedToBeOfflineOrServerError() = runTest {
        val client = client { throw kotlinx.io.IOException("offline") }
        try {
            val error = assertFailsWith<ProfileException> {
                HttpProfileRepository(client, StandardTestDispatcher(testScheduler)) { "access" }.getProfile()
            }
            assertEquals(ProfileException.Reason.CONNECTION, error.reason)
        } finally { client.close() }
    }

    private val valid = """{"id":"user-id","first_name":"Алёна","last_name":"Соловьёва","email":"alena@example.com","roles":["user"]}"""
    private fun client(handler: MockRequestHandler) = HttpClient(MockEngine(handler)) {
        defaultRequest { url("https://gateway.example/") }
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }

    @Test fun readsApiProfileWithOpaqueBearerTokenAndUtf8() = runTest {
        val client = client { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/me", request.url.encodedPath)
            assertEquals("Bearer opaque-access-token", request.headers[HttpHeaders.Authorization])
            respond(valid, headers = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8"))
        }
        try {
            assertEquals(UserProfile("user-id", "Алёна", "Соловьёва", "alena@example.com"),
                HttpProfileRepository(client, StandardTestDispatcher(testScheduler)) { "opaque-access-token" }.getProfile())
        } finally { client.close() }
    }

    @Test fun missingSessionNeverCallsGateway(): Unit = runTest {
        val client = client { error("No request expected") }
        try {
            val error = assertFailsWith<ProfileException> {
                HttpProfileRepository(client, StandardTestDispatcher(testScheduler)) { null }.getProfile()
            }
            assertEquals(ProfileException.Reason.UNAUTHORIZED, error.reason)
        } finally { client.close() }
    }

    @Test fun serverFailuresAreMappedWithoutLeakingTechnicalDetails() = runTest {
        for ((status, reason) in mapOf(401 to ProfileException.Reason.UNAUTHORIZED,
            403 to ProfileException.Reason.FORBIDDEN, 503 to ProfileException.Reason.UNAVAILABLE,
            400 to ProfileException.Reason.UNEXPECTED)) {
            val client = client { respond("private server details", HttpStatusCode.fromValue(status)) }
            try {
                val error = assertFailsWith<ProfileException> {
                    HttpProfileRepository(client, StandardTestDispatcher(testScheduler)) { "access" }.getProfile()
                }
                assertEquals(reason, error.reason)
                assertNull(error.message)
            } finally { client.close() }
        }
    }

    @Test fun malformedResponseDoesNotBecomeAnEmptySuccessfulProfile() = runTest {
        for (body in listOf("{}", """{"id":"user","first_name":"","last_name":"","email":""}""", "not json")) {
            val client = client { respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json")) }
            try {
                assertEquals(ProfileException.Reason.UNEXPECTED,
                    assertFailsWith<ProfileException> {
                        HttpProfileRepository(client, StandardTestDispatcher(testScheduler)) { "access" }.getProfile()
                    }.reason)
            } finally { client.close() }
        }
    }

    @Test fun retriesOnceAfter401WithRefreshedToken() = runTest {
        val seenTokens = mutableListOf<String?>()
        val refreshedFor = mutableListOf<String>()
        val client = client { request ->
            val auth = request.headers[HttpHeaders.Authorization]
            seenTokens += auth
            if (auth == "Bearer stale-token") {
                respond("", HttpStatusCode.Unauthorized)
            } else {
                respond(valid, headers = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8"))
            }
        }
        try {
            val repository = HttpProfileRepository(
                client = client,
                ioDispatcher = StandardTestDispatcher(testScheduler),
                refreshAccessToken = { failed ->
                    refreshedFor += failed
                    "fresh-token"
                },
                accessToken = { "stale-token" },
            )
            assertEquals(UserProfile("user-id", "Алёна", "Соловьёва", "alena@example.com"), repository.getProfile())
            assertEquals(listOf("stale-token"), refreshedFor)
            assertEquals(listOf<String?>("Bearer stale-token", "Bearer fresh-token"), seenTokens)
        } finally { client.close() }
    }

    @Test fun invalidatesSessionWhenRetriedRequestStillReturns401() = runTest {
        var invalidated = 0
        val client = client { respond("", HttpStatusCode.Unauthorized) }
        try {
            val repository = HttpProfileRepository(
                client = client,
                ioDispatcher = StandardTestDispatcher(testScheduler),
                refreshAccessToken = { "fresh-token" },
                onSessionInvalidated = { invalidated++ },
                accessToken = { "stale-token" },
            )
            val error = assertFailsWith<ProfileException> { repository.getProfile() }
            assertEquals(ProfileException.Reason.UNAUTHORIZED, error.reason)
            assertEquals(1, invalidated)
        } finally { client.close() }
    }

    @Test fun usesInjectedDispatcherAndPropagatesCancellation(): Unit = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val client = client { error("No request expected") }
        try {
            assertFailsWith<CancellationException> {
                HttpProfileRepository(client, dispatcher) {
                    assertSame(dispatcher, currentCoroutineContext()[ContinuationInterceptor])
                    throw CancellationException()
                }.getProfile()
            }
        } finally { client.close() }
    }
}
