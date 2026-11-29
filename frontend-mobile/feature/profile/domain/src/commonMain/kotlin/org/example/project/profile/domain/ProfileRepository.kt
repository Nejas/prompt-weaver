package org.example.project.profile.domain

fun interface ProfileRepository {
    suspend fun getProfile(): UserProfile
}
