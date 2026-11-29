package org.example.project.chat.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.example.project.chat.domain.ChatTemplateSnapshot
import org.example.project.chat.domain.ChatTemplateLoadIssue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.example.project.catalog.domain.CatalogRepository
import org.example.project.chat.domain.ChatTemplate
import org.example.project.chat.domain.ChatTemplateCategory
import org.example.project.chat.domain.ChatTemplateDraft
import org.example.project.chat.domain.ChatTemplateRepository
import kotlin.random.Random

class MergedChatTemplateRepository(
    private val catalog: CatalogRepository,
    private val local: LocalChatTemplateStore,
    private val processingDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ChatTemplateRepository {
    private val localMutex = Mutex()

    override fun categories(): Flow<ChatTemplateSnapshot> = flow {
        val issues = mutableSetOf<ChatTemplateLoadIssue>()
        var localTemplates = emptyList<ChatTemplate>()
        var localCategories = emptyList<String>()
        try {
            localMutex.withLock {
                localTemplates = local.read()
                localCategories = local.readCategories()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            issues += ChatTemplateLoadIssue.LOCAL_STORAGE
        }
        val remote = linkedMapOf<String, ChatTemplate>()
        fun snapshot(loading: Boolean): ChatTemplateSnapshot {
            val grouped = (remote.values + localTemplates).groupBy { it.category }
            val categories = (grouped.keys + localCategories).distinct().map { name ->
                val templates = grouped[name].orEmpty()
                ChatTemplateCategory(name, templates, templates.all { it.isLocal })
            }
            return ChatTemplateSnapshot(categories, loading, issues.toSet())
        }
        emit(snapshot(loading = true))
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            var hasMore = false
            try {
                val page = catalog.listTemplates(limit = 100, offset = offset)
                check(page.offset == offset && page.limit in 1..100 && page.templates.size <= page.limit)
                val previousSize = remote.size
                for (template in page.templates) {
                    remote[template.versionId] = ChatTemplate(
                        template.versionId, template.title, template.description, template.category, false,
                    )
                }
                hasMore = page.templates.size == page.limit
                // A server ignoring offset must not cause an endless pagination loop.
                check(!hasMore || remote.size > previousSize)
                offset += page.templates.size
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                issues += ChatTemplateLoadIssue.SERVER_CATALOG
                hasMore = false
            }
            emit(snapshot(loading = hasMore))
            if (!hasMore) break
        }
    }.flowOn(processingDispatcher)

    override suspend fun createCategory(name: String) {
        val normalizedName = name.trim()
        require(normalizedName.isNotEmpty()) { "Category name must not be blank" }
        localMutex.withLock {
            val categories = local.readCategories()
            if (normalizedName !in categories) local.saveCategories(categories + normalizedName)
        }
    }

    override suspend fun createTemplate(draft: ChatTemplateDraft) {
        val normalized = draft.copy(
            title = draft.title.trim(),
            description = draft.description.trim(),
            category = draft.category.trim(),
        )
        require(normalized.title.isNotEmpty()) { "Template title must not be blank" }
        require(normalized.category.isNotEmpty()) { "Template category must not be blank" }
        localMutex.withLock {
            val templates = local.read()
            local.save(
                templates + ChatTemplate(
                    id = "local-${Random.nextLong()}",
                    title = normalized.title,
                    description = normalized.description,
                    category = normalized.category,
                    isLocal = true,
                ),
            )
        }
    }
}
