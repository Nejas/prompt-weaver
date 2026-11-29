package org.example.project.chat.data
import org.example.project.chat.domain.ChatHistoryEntry
interface ChatHistoryStore {
    suspend fun read(userId: String): List<ChatHistoryEntry>
    suspend fun append(userId: String, entry: ChatHistoryEntry)
}
