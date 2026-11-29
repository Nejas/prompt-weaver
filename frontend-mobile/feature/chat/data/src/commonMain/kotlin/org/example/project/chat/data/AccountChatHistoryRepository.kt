package org.example.project.chat.data
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.example.project.chat.domain.ChatHistoryEntry
import org.example.project.chat.domain.ChatHistoryRepository

/** One instance belongs to one chat session; the account is never shared across logins. */
class AccountChatHistoryRepository(
    private val store: ChatHistoryStore,
    private val currentUserId: suspend () -> String,
) : ChatHistoryRepository {
    private val mutex = Mutex()
    private var userId: String? = null
    private suspend fun account(): String = mutex.withLock {
        userId ?: currentUserId().also { require(it.isNotBlank()); userId = it }
    }
    override suspend fun load() = store.read(account())
    override suspend fun append(entry: ChatHistoryEntry) = store.append(account(), entry)
}
