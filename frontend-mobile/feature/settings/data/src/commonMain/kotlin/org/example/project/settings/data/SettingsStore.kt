package org.example.project.settings.data
import org.example.project.settings.domain.AppSettings
interface SettingsStore {
    suspend fun read(): AppSettings
    suspend fun write(settings: AppSettings)
}
