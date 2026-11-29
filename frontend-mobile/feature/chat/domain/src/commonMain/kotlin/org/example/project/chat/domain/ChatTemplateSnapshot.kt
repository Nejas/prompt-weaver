package org.example.project.chat.domain

data class ChatTemplateSnapshot(
    val categories: List<ChatTemplateCategory>,
    val isLoading: Boolean = false,
    val issues: Set<ChatTemplateLoadIssue> = emptySet(),
)
