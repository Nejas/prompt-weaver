package org.example.project.profile.presentation

import org.example.project.profile.domain.UserProfile

data class ProfileState(
    val profile: UserProfile? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
    val isLoggingOut: Boolean = false,
    val logoutError: String? = null,
) {
    val firstName: String get() = profile?.firstName.orEmpty()
    val lastName: String get() = profile?.lastName.orEmpty()
    val email: String get() = profile?.email.orEmpty()
    val displayName: String get() = "$firstName $lastName".trim().ifBlank { email }
    val avatarInitial: String get() = displayName.firstOrNull()?.uppercase().orEmpty()
}
