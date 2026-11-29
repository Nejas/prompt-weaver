package org.example.project

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.example.project.settings.domain.AppSettings
import org.example.project.settings.domain.SettingsRepository
import org.example.project.settings.domain.SettingsSnapshot

internal fun testSettingsRepository(): SettingsRepository = object : SettingsRepository {
    private val mutableState = MutableStateFlow(SettingsSnapshot(loaded = true))
    override val state = mutableState.asStateFlow()
    override suspend fun load() = Unit
    override suspend fun update(change: (AppSettings) -> AppSettings) {
        mutableState.value = SettingsSnapshot(change(state.value.settings), loaded = true)
    }
}
