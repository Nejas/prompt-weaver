package org.example.project.chat.data

import org.example.project.network.HttpStatusResult
import org.example.project.network.NetworkErrorClassifier
import org.example.project.network.NetworkFailure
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
    private val errors: NetworkErrorClassifier = NetworkErrorClassifier(),
    private val accessToken: suspend () -> String?,
) : GenerationRepository {
    override suspend fun generate(request: GenerationRequest): GenerationResult = withContext(ioDispatcher) {
        val token = accessToken() ?: throw GenerationException(GenerationException.Reason.UNAUTHORIZED)
        try {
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
            when (val result = errors.classifyStatus(response.status.value)) {
                is HttpStatusResult.Success -> Unit
                is HttpStatusResult.ClientError -> throw GenerationException(when (result.code) {
                    401, 403 -> GenerationException.Reason.UNAUTHORIZED
                    400, 422 -> GenerationException.Reason.INVALID_INPUT
                    404 -> GenerationException.Reason.TEMPLATE_NOT_FOUND
                    429 -> GenerationException.Reason.RATE_LIMITED
                    else -> GenerationException.Reason.UNEXPECTED
                })
                is HttpStatusResult.ServerError -> throw GenerationException(GenerationException.Reason.UNAVAILABLE)
                is HttpStatusResult.UnexpectedStatus -> throw GenerationException(GenerationException.Reason.UNEXPECTED)
            }
            val result = response.body<GenerateResponseDto>()
            if (result.response.isBlank() || result.model.isBlank()) {
                throw GenerationException(GenerationException.Reason.UNEXPECTED)
            }
            GenerationResult(result.response, result.model)
        } catch (error: CancellationException) {
            throw error
        } catch (error: GenerationException) {
            throw error
        } catch (error: Exception) {
            val failure = errors.classify(error)
            throw GenerationException(failure.toGenerationReason())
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

private fun NetworkFailure.toGenerationReason(): GenerationException.Reason = when (kind) {
    NetworkFailure.Kind.OFFLINE -> GenerationException.Reason.OFFLINE
    NetworkFailure.Kind.TIMEOUT -> GenerationException.Reason.TIMEOUT
    NetworkFailure.Kind.CONNECTION -> GenerationException.Reason.CONNECTION
    NetworkFailure.Kind.SERVER -> GenerationException.Reason.UNAVAILABLE
    else -> GenerationException.Reason.UNEXPECTED
}
