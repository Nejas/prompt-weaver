package org.example.project.chat.domain
interface ChatHistoryRepository {
    suspend fun load(): List<ChatHistoryEntry>
    suspend fun append(entry: ChatHistoryEntry)
}
