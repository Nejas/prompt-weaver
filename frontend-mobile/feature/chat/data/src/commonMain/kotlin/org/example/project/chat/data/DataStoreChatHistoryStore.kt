package org.example.project.chat.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.Path.Companion.toPath
import org.example.project.chat.domain.*

class DataStoreChatHistoryStore(private val store: DataStore<Preferences>) : ChatHistoryStore {
    private val json = Json { ignoreUnknownKeys = true }
    private fun key(userId: String) = stringPreferencesKey("history:$userId")
    private fun decode(value: String?) = value?.let { json.decodeFromString<List<StoredHistoryEntry>>(it) }.orEmpty()
    override suspend fun read(userId: String): List<ChatHistoryEntry> = withContext(Dispatchers.IO) {
        decode(store.data.first()[key(userId)]).map { it.toDomain() }
    }
    override suspend fun append(userId: String, entry: ChatHistoryEntry): Unit = withContext(Dispatchers.IO + NonCancellable) {
        store.edit { values ->
            val existing = decode(values[key(userId)])
            if (existing.none { it.id == entry.id }) {
                values[key(userId)] = json.encodeToString(existing + StoredHistoryEntry(entry.id, entry.role.name, entry.text, entry.model))
            }
        }
    }
    companion object {
        fun create(path: String, scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) =
            DataStoreChatHistoryStore(PreferenceDataStoreFactory.createWithPath(scope = scope) { path.toPath() })
    }
}
@Serializable
private data class StoredHistoryEntry(val id: String, val role: String, val text: String, val model: String?) {
    fun toDomain() = ChatHistoryEntry(id, ChatHistoryRole.valueOf(role), text, model)
}
