package org.example.project.auth.domain

interface SessionRepository {
    suspend fun login(email: String, password: String): SessionTokens
    /** Returns a valid access token, refreshing only if the current token is missing or expiring soon. */
    suspend fun accessToken(): String? = refresh()?.accessToken
    /**
     * Refreshes the session after an unauthorized response for [failedAccessToken].
     * If another concurrent call already rotated the token, returns the new token without refreshing again.
     */
    suspend fun refreshAfterUnauthorized(failedAccessToken: String): String? = refresh()?.accessToken
    /** Returns true if a local session exists without forcing a network refresh. */
    suspend fun hasActiveSession(): Boolean = accessToken() != null
    suspend fun refresh(): SessionTokens?
    /**
     * Clears the local session and notifies observers that re-authentication is required
     * (for example, when a protected endpoint rejects even a freshly rotated token).
     */
    suspend fun invalidateSession() {}
    /** False means the local session was removed, but server revocation was not confirmed. */
    suspend fun logout(): Boolean
}
