package org.example.project.settings.presentation
import org.example.project.settings.domain.AppTheme
sealed interface SettingsIntent {
    data object Back : SettingsIntent
    data object Retry : SettingsIntent
    data class SelectTheme(val value: AppTheme) : SettingsIntent
    data class ChangeTextSize(val value: Int) : SettingsIntent
    data class SetSaveHistory(val value: Boolean) : SettingsIntent
}
