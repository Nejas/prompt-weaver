package org.example.project.chat.presentation

import org.example.project.chat.domain.ChatTemplateCategory
import org.example.project.chat.domain.ChatTemplate
import org.example.project.chat.domain.GenerationContext
import org.example.project.chat.domain.GenerationRequest

data class ChatState(
    val model: String? = null,
    val draft: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val historyLoading: Boolean = false,
    val historyError: String? = null,
    val generationContext: GenerationContext? = null,
    val appliedTemplateTitle: String? = null,
    val pendingGenerationContext: GenerationContext? = null,
    val generating: Boolean = false,
    val generationError: String? = null,
    val failedGeneration: GenerationRequest? = null,
    val templateCategories: List<ChatTemplateCategory> = emptyList(),
    val templatesLoading: Boolean = false,
    val templatesError: String? = null,
    val selectedCategory: String? = null,
    val selectedTemplate: ChatTemplate? = null,
    val categoryDraft: String = "",
    val templateTitleDraft: String = "",
    val templateDescriptionDraft: String = "",
    val templateCategoryDraft: String = "",
    val templateFormVisible: Boolean = false,
    val creatingCategory: Boolean = false,
    val templateFormError: String? = null,
    val templateSaving: Boolean = false,
    val categorySaving: Boolean = false,
    val pendingPrompt: String? = null,
)

sealed interface ChatMessage {
    data class User(val text: String) : ChatMessage
    data class Assistant(val text: String, val model: String) : ChatMessage
}
