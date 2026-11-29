package org.example.project.profile.presentation

sealed interface ProfileIntent {
    data object Back : ProfileIntent
    data object OpenChat : ProfileIntent
    data object Retry : ProfileIntent
    data object Logout : ProfileIntent
    data object OpenSettings : ProfileIntent
}
