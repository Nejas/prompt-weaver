package org.example.project.chat.domain
data class ChatHistoryEntry(val id: String, val role: ChatHistoryRole, val text: String, val model: String? = null)
