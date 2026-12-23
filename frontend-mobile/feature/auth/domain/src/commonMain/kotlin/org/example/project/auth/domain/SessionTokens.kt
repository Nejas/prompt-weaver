package org.example.project.auth.domain

class SessionTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Int,
    val expiresAtEpochMillis: Long? = null,
) {
    fun isExpiringSoon(
        nowEpochMillis: Long,
        leewayMillis: Long = DEFAULT_EXPIRY_LEEWAY_MILLIS,
    ): Boolean {
        val expiresAt = expiresAtEpochMillis ?: return true
        if (expiresIn <= 0) return true
        val estimatedIssuedAt = expiresAt - expiresIn.toLong() * 1_000L
        if (nowEpochMillis < estimatedIssuedAt - CLOCK_BACKWARD_TOLERANCE_MILLIS) return true
        val effectiveLeeway = minOf(leewayMillis, (expiresIn.toLong() * 1_000L) / 2L)
        return nowEpochMillis + effectiveLeeway >= expiresAt
    }

    companion object {
        const val DEFAULT_EXPIRY_LEEWAY_MILLIS: Long = 30_000L
        const val CLOCK_BACKWARD_TOLERANCE_MILLIS: Long = 60_000L
        const val MAX_EXPIRES_IN_SECONDS: Int = 30 * 24 * 60 * 60
    }
}
