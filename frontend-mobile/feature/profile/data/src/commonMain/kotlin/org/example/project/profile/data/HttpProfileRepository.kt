package org.example.project.profile.data

import org.example.project.network.HttpStatusResult
import org.example.project.network.NetworkErrorClassifier
import org.example.project.network.NetworkFailure
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.example.project.profile.domain.ProfileException
import org.example.project.profile.domain.ProfileRepository
import org.example.project.profile.domain.UserProfile

class HttpProfileRepository(
    private val client: HttpClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val errors: NetworkErrorClassifier = NetworkErrorClassifier(),
    private val refreshAccessToken: (suspend (failedToken: String) -> String?)? = null,
    private val onSessionInvalidated: (suspend () -> Unit)? = null,
    private val accessToken: suspend () -> String?,
) : ProfileRepository {
    override suspend fun getProfile(): UserProfile = withContext(ioDispatcher) {
        val initialToken = accessToken()?.takeIf { it.isNotBlank() } ?: run {
            onSessionInvalidated?.invoke()
            throw ProfileException(ProfileException.Reason.UNAUTHORIZED)
        }
        try {
            var response = client.get("api/v1/me") { bearerAuth(initialToken) }
            if (response.status.value == 401 && refreshAccessToken != null) {
                val refreshedToken = refreshAccessToken.invoke(initialToken)?.takeIf { it.isNotBlank() } ?: run {
                    onSessionInvalidated?.invoke()
                    throw ProfileException(ProfileException.Reason.UNAUTHORIZED)
                }
                response = client.get("api/v1/me") { bearerAuth(refreshedToken) }
            }
            if (response.status.value == 401) {
                onSessionInvalidated?.invoke()
                throw ProfileException(ProfileException.Reason.UNAUTHORIZED)
            }
            when (val result = errors.classifyStatus(response.status.value)) {
                is HttpStatusResult.Success -> Unit
                is HttpStatusResult.ClientError -> throw ProfileException(when (result.code) {
                    401 -> ProfileException.Reason.UNAUTHORIZED
                    403 -> ProfileException.Reason.FORBIDDEN
                    else -> ProfileException.Reason.UNEXPECTED
                })
                is HttpStatusResult.ServerError -> throw ProfileException(ProfileException.Reason.UNAVAILABLE)
                is HttpStatusResult.UnexpectedStatus -> throw ProfileException(ProfileException.Reason.UNEXPECTED)
            }
            val profile = response.body<UserProfileDto>()
            if (profile.id.isBlank() || profile.email.isBlank()) throw ProfileException(ProfileException.Reason.UNEXPECTED)
            profile.toDomain()
        } catch (error: CancellationException) {
            throw error
        } catch (error: ProfileException) {
            throw error
        } catch (error: Exception) {
            val failure = errors.classify(error)
            throw ProfileException(failure.toProfileReason())
        }
    }
}

private fun NetworkFailure.toProfileReason(): ProfileException.Reason = when (kind) {
    NetworkFailure.Kind.OFFLINE -> ProfileException.Reason.OFFLINE
    NetworkFailure.Kind.TIMEOUT -> ProfileException.Reason.TIMEOUT
    NetworkFailure.Kind.CONNECTION -> ProfileException.Reason.CONNECTION
    NetworkFailure.Kind.SERVER -> ProfileException.Reason.UNAVAILABLE
    else -> ProfileException.Reason.UNEXPECTED
}
