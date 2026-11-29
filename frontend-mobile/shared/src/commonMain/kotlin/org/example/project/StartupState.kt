package org.example.project

import org.example.project.auth.domain.SessionRecoveryError

data class StartupState(val isLoading: Boolean = false, val error: SessionRecoveryError? = null)
