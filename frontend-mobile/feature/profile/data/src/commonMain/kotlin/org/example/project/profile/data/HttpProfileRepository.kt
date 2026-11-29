package org.example.project.profile.data

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import org.example.project.profile.domain.ProfileException
import org.example.project.profile.domain.ProfileRepository
import org.example.project.profile.domain.UserProfile

class HttpProfileRepository(
    private val client: HttpClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val accessToken: suspend () -> String?,
) : ProfileRepository {
    override suspend fun getProfile(): UserProfile = withContext(ioDispatcher) {
        try {
            val token = accessToken()?.takeIf { it.isNotBlank() }
                ?: throw ProfileException(ProfileException.Reason.UNAUTHORIZED)
            val response = client.get("api/v1/me") { bearerAuth(token) }
            when (response.status.value) {
                401, 403 -> throw ProfileException(ProfileException.Reason.UNAUTHORIZED)
                in 500..599 -> throw ProfileException(ProfileException.Reason.UNAVAILABLE)
            }
            if (!response.status.isSuccess()) throw ProfileException(ProfileException.Reason.UNEXPECTED)
            val profile = response.body<UserProfileDto>()
            if (profile.id.isBlank() || profile.email.isBlank()) throw ProfileException(ProfileException.Reason.UNEXPECTED)
            profile.toDomain()
        } catch (error: CancellationException) {
            throw error
        } catch (error: ProfileException) {
            throw error
        } catch (_: HttpRequestTimeoutException) {
            throw ProfileException(ProfileException.Reason.UNAVAILABLE)
        } catch (_: IOException) {
            throw ProfileException(ProfileException.Reason.UNAVAILABLE)
        } catch (_: Exception) {
            throw ProfileException(ProfileException.Reason.UNEXPECTED)
        }
    }
}
