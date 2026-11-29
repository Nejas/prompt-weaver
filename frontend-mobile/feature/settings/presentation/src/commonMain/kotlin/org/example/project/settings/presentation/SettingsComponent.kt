package org.example.project.settings.presentation

import com.arkivanov.decompose.ComponentContext
import kotlinx.coroutines.flow.StateFlow
import org.example.project.settings.domain.AppSettings
import org.example.project.settings.domain.SettingsSnapshot

class SettingsComponent(
    context: ComponentContext,
    val state: StateFlow<SettingsSnapshot>,
    private val onChange: ((AppSettings) -> AppSettings) -> Unit,
    private val onReload: () -> Unit,
    private val onBack: () -> Unit,
) : ComponentContext by context {
    fun onIntent(intent: SettingsIntent) {
        when (intent) {
            SettingsIntent.Back -> onBack()
            SettingsIntent.Retry -> onReload()
            is SettingsIntent.SelectTheme -> onChange { it.copy(theme = intent.value) }
            is SettingsIntent.ChangeTextSize -> onChange { it.copy(textSize = intent.value.coerceIn(12, 22)) }
            is SettingsIntent.SetSaveHistory -> onChange { it.copy(saveHistory = intent.value) }
        }
    }
}
