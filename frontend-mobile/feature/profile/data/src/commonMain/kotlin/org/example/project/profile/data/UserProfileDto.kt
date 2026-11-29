package org.example.project.profile.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.example.project.profile.domain.UserProfile

@Serializable
internal data class UserProfileDto(
    val id: String,
    @SerialName("first_name") val firstName: String,
    @SerialName("last_name") val lastName: String,
    val email: String,
) {
    fun toDomain() = UserProfile(id, firstName, lastName, email)
}
