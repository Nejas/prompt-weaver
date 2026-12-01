package org.example.project.auth.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import org.example.project.auth.domain.*
import org.example.project.network.NetworkErrorClassifier
import kotlin.test.*

class SessionNetworkErrorsTest {
    @Test fun failedRefreshPreservesTokensAndDistinguishesOfflineFromServer() = runTest {
        val saved = SessionTokens("access", "refresh", 900)
        var clears = 0
        val store = object : TokenStore {
            override suspend fun read() = saved
            override suspend fun write(tokens: SessionTokens) = error("Must not overwrite tokens")
            override suspend fun clear() { clears++ }
        }
        for (serverReply in listOf(false, true)) {
            val client = HttpClient(MockEngine {
                if (serverReply) respond("private details", HttpStatusCode.InternalServerError)
                else throw IOException("offline")
            }) {
                install(ContentNegotiation) { json() }
                defaultRequest { url("https://gateway.example/") }
            }
            try {
                val sessions = SessionClient(client, store, Dispatchers.Unconfined, NetworkErrorClassifier { true })
                val error = assertFailsWith<AuthException.Unavailable> { sessions.refresh() }
                assertEquals(if (serverReply) AuthUnavailableReason.SERVER else AuthUnavailableReason.OFFLINE, error.reason)
                assertEquals(0, clears)
            } finally { client.close() }
        }
    }

    @Test fun storageFailureIsNotClassifiedAsNetworkFailure(): Unit = runTest {
        val failure = IOException("storage")
        val store = object : TokenStore {
            override suspend fun read(): SessionTokens? = throw failure
            override suspend fun write(tokens: SessionTokens) = Unit
            override suspend fun clear() = Unit
        }
        val client = HttpClient(MockEngine { error("No request expected") })
        try {
            assertSame(failure, assertFailsWith<AuthException.LocalSessionStorage> {
                SessionClient(client, store, Dispatchers.Unconfined, NetworkErrorClassifier { true }).refresh()
            }.cause)
        } finally { client.close() }
    }
}
