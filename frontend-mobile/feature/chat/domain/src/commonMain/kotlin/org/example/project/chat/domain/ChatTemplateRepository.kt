package org.example.project.chat.domain
import kotlinx.coroutines.flow.Flow

interface ChatTemplateRepository {
    /** Emits local data first, followed by merged catalog pages and source failures. */
    fun categories(): Flow<ChatTemplateSnapshot>

    suspend fun createCategory(name: String)

    suspend fun createTemplate(draft: ChatTemplateDraft)
}
