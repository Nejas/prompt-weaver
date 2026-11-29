package org.example.project.settings.domain
data class SettingsSnapshot(
    val settings: AppSettings = AppSettings(),
    val loaded: Boolean = false,
    val error: SettingsStorageError? = null,
)
