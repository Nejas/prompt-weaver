package org.example.project.settings.domain
import kotlinx.coroutines.flow.StateFlow
interface SettingsRepository {
    val state: StateFlow<SettingsSnapshot>
    suspend fun load()
    suspend fun update(change: (AppSettings) -> AppSettings)
}
