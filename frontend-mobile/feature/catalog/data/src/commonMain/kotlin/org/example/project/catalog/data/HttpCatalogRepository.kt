package org.example.project.catalog.data

import org.example.project.network.HttpStatusResult
import org.example.project.network.NetworkErrorClassifier
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.http.contentType
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.appendPathSegments
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.example.project.catalog.domain.CatalogException
import org.example.project.catalog.domain.CatalogRepository
import org.example.project.catalog.domain.ComposedPrompt
import org.example.project.catalog.domain.TemplateDetails
import org.example.project.catalog.domain.TemplatePage

class HttpCatalogRepository(private val client: HttpClient, private val ioDispatcher: CoroutineDispatcher, private val errors: NetworkErrorClassifier = NetworkErrorClassifier()) : CatalogRepository {
    override suspend fun listTemplates(limit: Int, offset: Int): TemplatePage = request {
        client.get("api/v1/templates") {
            parameter("limit", limit)
            parameter("offset", offset)
        }.checked().body<TemplatePageDto>().toDomain()
    }

    override suspend fun getTemplate(versionId: String): TemplateDetails = request {
        client.get {
            url { appendPathSegments("api", "v1", "templates", versionId) }
        }.checked().body<TemplateDetailsDto>().toDomain()
    }

    override suspend fun composePrompt(versionId: String, parameters: Map<String, String>): ComposedPrompt = request {
        client.post("api/v1/prompts/compose") {
            contentType(ContentType.Application.Json)
            setBody(ComposeRequestDto(versionId, parameters))
        }.checked().body<ComposedPromptDto>().toDomain()
    }

    private fun HttpResponse.checked(): HttpResponse = when (val result = errors.classifyStatus(status.value)) {
        is HttpStatusResult.Success -> this
        is HttpStatusResult.ClientError -> throw when (result.code) {
            400, 422 -> CatalogException.InvalidInput()
            404 -> CatalogException.NotFound()
            else -> CatalogException.Unexpected()
        }
        is HttpStatusResult.ServerError -> throw CatalogException.Unavailable()
        is HttpStatusResult.UnexpectedStatus -> throw CatalogException.Unexpected()
    }

    private suspend fun <T> request(block: suspend () -> T): T = try {
        withContext(ioDispatcher) { block() }
    } catch (error: Exception) {
        if (error is CatalogException) throw error
        val failure = errors.classify(error)
        if (failure.isUnavailable) throw CatalogException.Unavailable(error)
        throw CatalogException.Unexpected(error)
    }
}
