package org.example.project.auth.presentation

data class RegistrationState(
    val firstName: String = "",
    val lastName: String = "",
    val email: String = "",
    val password: String = "",
    val isSubmitting: Boolean = false,
    val error: AuthUiMessage? = null,
) {
    override fun toString(): String =
        "RegistrationState(firstName=$firstName, lastName=$lastName, email=$email, password=***, isSubmitting=$isSubmitting, error=$error)"
}
