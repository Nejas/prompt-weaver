package org.example.project.chat.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.*
import io.ktor.http.content.TextContent
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.serialization.json.*
import org.example.project.chat.domain.*
import kotlin.test.*

class HttpGenerationRepositoryTest {
    @Test
    fun generationRunsOnInjectedDispatcherAndReturnsToCaller() = runBlocking {
        val dispatcher = object : CoroutineDispatcher() {
            var dispatches = 0
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatches++
                block.run()
            }
        }
        val caller = coroutineContext[ContinuationInterceptor]
        val client = client {
            respond("""{"response":"Answer","model":"actual-model"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        try {
            val result = HttpGenerationRepository(client, dispatcher) {
                assertSame(dispatcher, currentCoroutineContext()[ContinuationInterceptor])
                "access"
            }.generate(request)
            assertEquals(GenerationResult("Answer", "actual-model"), result)
            assertTrue(dispatcher.dispatches > 0)
            assertSame(caller, coroutineContext[ContinuationInterceptor])
        } finally { client.close() }
    }

    @Test
    fun invalidModeCombinationsAreRejectedBeforeSending() {
        assertFailsWith<IllegalArgumentException> { GenerationContext("v1", localPrompt = "Instruction") }
        assertFailsWith<IllegalArgumentException> { GenerationContext(parameters = mapOf("topic" to "KMP")) }
        assertFailsWith<IllegalArgumentException> { GenerationContext(localPrompt = " ") }
        assertFailsWith<IllegalArgumentException> { GenerationContext(templateVersionId = " ") }
    }

    private val request = GenerationRequest(GenerationContext("v1", mapOf("topic" to "KMP")), "Question")

    @Test
    fun sendsPlainAndLocalRequestsWithoutServerTemplate() = runBlocking {
        for (instruction in listOf(null, "Explain step by step")) {
            val client = client { outgoing ->
                val json = Json.parseToJsonElement((outgoing.body as TextContent).text).jsonObject
                assertEquals("Question", json.getValue("message").jsonPrimitive.content)
                assertEquals("Bearer access", outgoing.headers[HttpHeaders.Authorization])
                assertFalse(json.containsKey("template_version_id"))
                assertFalse(json.containsKey("parameters"))
                assertEquals(instruction, json["local_prompt"]?.jsonPrimitive?.contentOrNull)
                assertEquals(if (instruction == null) setOf("message") else setOf("message", "local_prompt"), json.keys)
                respond("""{"response":"Answer","model":"server-model"}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
            try {
                val context = instruction?.let { GenerationContext(localPrompt = it) }
                assertEquals(GenerationResult("Answer", "server-model"), HttpGenerationRepository(client, Dispatchers.Unconfined) { "access" }.generate(GenerationRequest(context, "Question")))
            } finally { client.close() }
        }
    }

    @Test
    fun sendsAuthorizedContractAndReadsAnswer() = runBlocking {
        val client = client { outgoing ->
            assertEquals("/api/v1/prompts/generate", outgoing.url.encodedPath)
            assertEquals(HttpMethod.Post, outgoing.method)
            assertEquals("Bearer access", outgoing.headers[HttpHeaders.Authorization])
            val json = Json.parseToJsonElement((outgoing.body as TextContent).text).jsonObject
            assertEquals("v1", json.getValue("template_version_id").jsonPrimitive.content)
            assertEquals("KMP", json.getValue("parameters").jsonObject.getValue("topic").jsonPrimitive.content)
            assertEquals("Question", json.getValue("message").jsonPrimitive.content)
            assertFalse(json.containsKey("local_prompt"))
            respond("""{"response":"Answer","model":"server-model","usage":{}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        try {
            assertEquals(GenerationResult("Answer", "server-model"), HttpGenerationRepository(client, Dispatchers.Unconfined) { "access" }.generate(request))
        } finally { client.close() }
    }

    @Test
    fun mapsHttpFailuresWithoutExposingServerDetails() = runBlocking {
        val cases = mapOf(
            401 to GenerationException.Reason.UNAUTHORIZED,
            403 to GenerationException.Reason.FORBIDDEN,
            422 to GenerationException.Reason.INVALID_INPUT,
            404 to GenerationException.Reason.TEMPLATE_NOT_FOUND,
            429 to GenerationException.Reason.RATE_LIMITED,
            503 to GenerationException.Reason.MODEL_BUSY,
            504 to GenerationException.Reason.TIMEOUT,
            500 to GenerationException.Reason.UNAVAILABLE,
        )
        for ((status, expected) in cases) {
            val client = client { respond("private server details", HttpStatusCode.fromValue(status)) }
            try {
                val error = assertFailsWith<GenerationException> {
                    HttpGenerationRepository(client, Dispatchers.Unconfined) { "access" }.generate(request)
                }
                assertEquals(expected, error.reason)
                assertEquals(null, error.message)
            } finally { client.close() }
        }
    }

    @Test
    fun missingSessionDoesNotSendRequestAndCancellationPropagates(): Unit = runBlocking {
        val client = client { error("Must not send") }
        try {
            assertEquals(GenerationException.Reason.UNAUTHORIZED,
                assertFailsWith<GenerationException> { HttpGenerationRepository(client, Dispatchers.Unconfined) { null }.generate(request) }.reason)
            assertFailsWith<CancellationException> {
                HttpGenerationRepository(client, Dispatchers.Unconfined) { throw CancellationException() }.generate(request)
            }
        } finally { client.close() }
    }

    @Test
    fun rejectsEmptyAndMalformedAnswers() = runBlocking {
        for (body in listOf("""{"response":"  ","model":"m"}""", """{"response":null,"model":"m"}""", """{"response":"Answer"}""", """{"response":"Answer","model":null}""", """{"response":"Answer","model":" "}""", "{}")) {
            val client = client { respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json")) }
            try {
                assertEquals(GenerationException.Reason.UNEXPECTED,
                    assertFailsWith<GenerationException> { HttpGenerationRepository(client, Dispatchers.Unconfined) { "access" }.generate(request) }.reason)
            } finally { client.close() }
        }
    }

    @Test
    fun retriesOnceAfter401WithRefreshedToken() = runBlocking {
        val seenTokens = mutableListOf<String?>()
        val refreshedFor = mutableListOf<String>()
        val client = client { outgoing ->
            val auth = outgoing.headers[HttpHeaders.Authorization]
            seenTokens += auth
            if (auth == "Bearer stale-token") {
                respond("", HttpStatusCode.Unauthorized)
            } else {
                respond("""{"response":"Answer","model":"server-model"}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        try {
            val repository = HttpGenerationRepository(
                client = client,
                ioDispatcher = Dispatchers.Unconfined,
                refreshAccessToken = { failed ->
                    refreshedFor += failed
                    "fresh-token"
                },
                accessToken = { "stale-token" },
            )
            assertEquals(GenerationResult("Answer", "server-model"), repository.generate(request))
            assertEquals(listOf("stale-token"), refreshedFor)
            assertEquals(listOf<String?>("Bearer stale-token", "Bearer fresh-token"), seenTokens)
        } finally { client.close() }
    }

    @Test
    fun invalidatesSessionWhenRetriedRequestStillReturns401() = runBlocking {
        var invalidated = 0
        val client = client { respond("", HttpStatusCode.Unauthorized) }
        try {
            val repository = HttpGenerationRepository(
                client = client,
                ioDispatcher = Dispatchers.Unconfined,
                refreshAccessToken = { "fresh-token" },
                onSessionInvalidated = { invalidated++ },
                accessToken = { "stale-token" },
            )
            val error = assertFailsWith<GenerationException> { repository.generate(request) }
            assertEquals(GenerationException.Reason.UNAUTHORIZED, error.reason)
            assertEquals(1, invalidated)
        } finally { client.close() }
    }

    private fun client(handler: MockRequestHandler) = HttpClient(MockEngine(handler)) {
        defaultRequest { url("https://gateway.example/") }
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
}
