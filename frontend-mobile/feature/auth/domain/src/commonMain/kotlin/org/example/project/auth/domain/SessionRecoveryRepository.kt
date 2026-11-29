package org.example.project.auth.domain

fun interface SessionRecoveryRepository {
    /** A fresh attempt; transient failures must not be treated as an absent session. */
    suspend fun restore(): SessionRecoveryResult
}
