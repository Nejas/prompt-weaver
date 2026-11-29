package org.example.project.chat.presentation

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.example.project.chat.domain.*
import kotlin.random.Random

/** Serializes history loading/writes within the lifetime of one chat component. */
internal class ChatHistorySession(
    private val scope: CoroutineScope,
    private val repository: ChatHistoryRepository,
    private val enabled: () -> Boolean,
    private val onRestore: (List<ChatMessage>) -> Unit,
    private val onStatus: (Boolean, String?) -> Unit,
) {
    private val writes = Channel<ChatHistoryEntry>(Channel.UNLIMITED)
    private val liveIds = mutableSetOf<String>()
    private var restored = false
    private var pendingWrite: ChatHistoryEntry? = null
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        onStatus(true, null)
        job = scope.launch {
            try {
                val saved = repository.load()
                ensureActive()
                if (!restored) {
                    onRestore(saved.filterNot { it.id in liveIds }.map { entry ->
                        when (entry.role) {
                            ChatHistoryRole.USER -> ChatMessage.User(entry.text)
                            ChatHistoryRole.ASSISTANT -> ChatMessage.Assistant(entry.text, entry.model.orEmpty())
                        }
                    })
                    restored = true
                }
                onStatus(false, null)
                while (true) {
                    val entry = pendingWrite ?: writes.receive()
                    pendingWrite = entry
                    repository.append(entry)
                    pendingWrite = null
                }
            } catch (error: CancellationException) { throw error }
            catch (_: Exception) {
                onStatus(false, "Не удалось загрузить или сохранить историю. Текущий чат доступен; повторите попытку.")
            }
        }
    }

    fun record(message: ChatMessage) {
        val id = "${Random.nextLong()}-${Random.nextLong()}"
        liveIds += id
        if (!enabled()) return
        val entry = when (message) {
            is ChatMessage.User -> ChatHistoryEntry(id, ChatHistoryRole.USER, message.text)
            is ChatMessage.Assistant -> ChatHistoryEntry(id, ChatHistoryRole.ASSISTANT, message.text, message.model)
        }
        writes.trySend(entry)
    }
}
