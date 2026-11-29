package org.example.project.settings.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.example.project.settings.domain.*

class PersistentSettingsRepository(private val store: SettingsStore) : SettingsRepository {
    private val mutex = Mutex()
    private val mutableState = MutableStateFlow(SettingsSnapshot())
    override val state = mutableState.asStateFlow()

    override suspend fun load() { mutex.withLock {
        try {
            val saved = store.read()
            mutableState.value = SettingsSnapshot(saved.copy(textSize = saved.textSize.coerceIn(12, 22)), loaded = true)
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { mutableState.value = state.value.copy(error = SettingsStorageError.READ) }
    } }

    override suspend fun update(change: (AppSettings) -> AppSettings) { mutex.withLock {
        if (!state.value.loaded) {
            mutableState.value = state.value.copy(error = SettingsStorageError.READ)
            return@withLock
        }
        val next = change(state.value.settings).let { it.copy(textSize = it.textSize.coerceIn(12, 22)) }
        try {
            withContext(NonCancellable) { store.write(next) }
            mutableState.value = SettingsSnapshot(next, loaded = true)
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { mutableState.value = state.value.copy(error = SettingsStorageError.WRITE) }
    } }
}
