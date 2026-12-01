package org.example.project.auth.data

import org.example.project.network.NetworkErrorClassifier
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.example.project.auth.domain.AuthException
import org.example.project.auth.domain.AuthRepository
import org.example.project.auth.domain.RegisteredUser
import org.example.project.auth.domain.Registration

class HttpAuthRepository(
    private val client: HttpClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val errors: NetworkErrorClassifier = NetworkErrorClassifier(),
) : AuthRepository {
    override suspend fun register(registration: Registration): RegisteredUser = request {
        client.post("api/v1/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegistrationRequestDto.from(registration))
        }.checked().body<RegisteredUserDto>().toDomain()
    }

    private fun HttpResponse.checked(): HttpResponse {
        errors.checkRegistrationStatus(status.value)
        return this
    }

    private suspend fun <T> request(block: suspend () -> T): T = try {
        withContext(ioDispatcher) { block() }
    } catch (error: Exception) {
        throw errors.authException(error)
    }
}
