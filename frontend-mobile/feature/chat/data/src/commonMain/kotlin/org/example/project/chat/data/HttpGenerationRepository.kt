package org.example.project.chat.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.example.project.chat.domain.*

class HttpGenerationRepository(
    private val client: HttpClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val accessToken: suspend () -> String?,
) : GenerationRepository {
    override suspend fun generate(request: GenerationRequest): GenerationResult = withContext(ioDispatcher) {
        try {
            val token = accessToken() ?: throw GenerationException(GenerationException.Reason.UNAUTHORIZED)
            val response = client.post("api/v1/prompts/generate") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                timeout { requestTimeoutMillis = 120_000; socketTimeoutMillis = 120_000 }
                setBody(GenerateRequestDto(
                    templateVersionId = request.context?.templateVersionId,
                    parameters = request.context?.parameters.orEmpty(),
                    message = request.message,
                    localPrompt = request.context?.localPrompt,
                ))
            }
            val reason = when (response.status.value) {
                401, 403 -> GenerationException.Reason.UNAUTHORIZED
                400, 422 -> GenerationException.Reason.INVALID_INPUT
                404 -> GenerationException.Reason.TEMPLATE_NOT_FOUND
                429 -> GenerationException.Reason.RATE_LIMITED
                in 500..599 -> GenerationException.Reason.UNAVAILABLE
                else -> if (response.status.isSuccess()) null else GenerationException.Reason.UNEXPECTED
            }
            if (reason != null) throw GenerationException(reason)
            val result = response.body<GenerateResponseDto>()
            if (result.response.isBlank() || result.model.isBlank()) {
                throw GenerationException(GenerationException.Reason.UNEXPECTED)
            }
            GenerationResult(result.response, result.model)
        } catch (error: CancellationException) {
            throw error
        } catch (error: GenerationException) {
            throw error
        } catch (_: kotlinx.io.IOException) {
            throw GenerationException(GenerationException.Reason.UNAVAILABLE)
        } catch (_: io.ktor.client.plugins.HttpRequestTimeoutException) {
            throw GenerationException(GenerationException.Reason.UNAVAILABLE)
        } catch (_: Exception) {
            throw GenerationException(GenerationException.Reason.UNEXPECTED)
        }
    }
}

@Serializable
internal data class GenerateRequestDto(
    @SerialName("template_version_id") val templateVersionId: String? = null,
    val parameters: Map<String, String> = emptyMap(),
    val message: String,
    @SerialName("local_prompt") val localPrompt: String? = null,
)

@Serializable
internal data class GenerateResponseDto(val response: String, val model: String)
