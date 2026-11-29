package org.example.project.chat.data

import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.ContinuationInterceptor
import org.example.project.chat.domain.ChatTemplateLoadIssue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.example.project.catalog.domain.CatalogRepository
import org.example.project.catalog.domain.ComposedPrompt
import org.example.project.catalog.domain.TemplateDetails
import org.example.project.catalog.domain.TemplatePage
import org.example.project.catalog.domain.TemplateSummary
import org.example.project.chat.domain.ChatTemplate
import org.example.project.chat.domain.ChatTemplateDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class MergedChatTemplateRepositoryTest {
    @Test
    fun snapshotsAreProducedOnInjectedDispatcher() = runBlocking {
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
        }
        val local = object : LocalChatTemplateStore by FakeLocalStore() {
            override suspend fun read(): List<ChatTemplate> {
                assertEquals(dispatcher, currentCoroutineContext()[ContinuationInterceptor])
                return listOf(ChatTemplate("local", "Tutor", "", "Local", true))
            }
        }
        val result = MergedChatTemplateRepository(FakeCatalogRepository(), local, dispatcher).categories().last()
        assertEquals("local", result.categories.single().templates.single().id)
    }

    @Test
    fun exactPageSizeFinishesOnEmptyNextPage() = runBlocking {
        val catalog = FakeCatalogRepository((0 until 100).map { template("remote-$it", "Plans") })
        val result = MergedChatTemplateRepository(catalog, FakeLocalStore()).categories().last()
        assertEquals(listOf(0, 100), catalog.offsets)
        assertEquals(100, result.categories.single().templates.size)
        assertTrue(result.issues.isEmpty())
        assertFalse(result.isLoading)
    }

    @Test
    fun bothSourceFailuresRemainExplicit() = runBlocking {
        val catalog = FakeCatalogRepository().also { it.failAtOffset = 0 }
        val result = MergedChatTemplateRepository(catalog, FakeLocalStore(failRead = true)).categories().last()
        assertTrue(result.categories.isEmpty())
        assertEquals(setOf(ChatTemplateLoadIssue.LOCAL_STORAGE, ChatTemplateLoadIssue.SERVER_CATALOG), result.issues)
        assertFalse(result.isLoading)
    }

    @Test
    fun localDataIsFirstSnapshotEvenWhenNetworkFails() = runBlocking {
        val local = ChatTemplate("local", "My template", "Instruction", "Personal", true)
        val catalog = FakeCatalogRepository().also { it.failAtOffset = 0 }
        val repository = MergedChatTemplateRepository(catalog, FakeLocalStore(listOf(local), listOf("Empty")))

        val first = repository.categories().first()

        assertEquals(listOf("Personal", "Empty"), first.categories.map { it.name })
        assertEquals(listOf(local), first.categories.first().templates)
        assertTrue(first.isLoading)
        assertTrue(first.issues.isEmpty())
    }

    @Test
    fun offlineCatalogStillReturnsLocalTemplatesAndCategories() = runBlocking {
        val local = ChatTemplate("local", "Tutor", "Instruction", "Personal", true)
        val catalog = FakeCatalogRepository().also { it.failAtOffset = 0 }
        val result = MergedChatTemplateRepository(catalog, FakeLocalStore(listOf(local), listOf("Empty"))).categories().last()
        assertEquals(listOf("Personal", "Empty"), result.categories.map { it.name })
        assertEquals(listOf(local), result.categories.first().templates)
        assertEquals(setOf(ChatTemplateLoadIssue.SERVER_CATALOG), result.issues)
        assertFalse(result.isLoading)
    }

    @Test
    fun paginationLoadsMoreThanHundredTemplatesAndMergesSharedCategories() = runBlocking {
        val catalog = FakeCatalogRepository((0 until 250).map { template("remote-$it", "Plans") })
        val local = ChatTemplate("local", "My plan", "", "Plans", true)
        val snapshots = MergedChatTemplateRepository(catalog, FakeLocalStore(listOf(local))).categories().toList()
        assertEquals(listOf(0, 100, 200), catalog.offsets)
        assertEquals(listOf(1, 101, 201, 251), snapshots.map { it.categories.single().templates.size })
        assertEquals(251, snapshots.last().categories.single().templates.map { it.id }.distinct().size)
        assertFalse(snapshots.last().isLoading)
        assertTrue(snapshots.last().issues.isEmpty())
    }

    @Test
    fun middlePageFailureKeepsLoadedPagesAndRetryCompletesCatalog() = runBlocking {
        val catalog = FakeCatalogRepository((0 until 150).map { template("remote-$it", "Plans") })
            .also { it.failAtOffset = 100 }
        val local = ChatTemplate("local", "Tutor", "", "Local", true)
        val repository = MergedChatTemplateRepository(catalog, FakeLocalStore(listOf(local)))
        val partial = repository.categories().last()
        assertEquals(101, partial.categories.sumOf { it.templates.size })
        assertEquals(setOf(ChatTemplateLoadIssue.SERVER_CATALOG), partial.issues)
        catalog.failAtOffset = null
        val recovered = repository.categories().last()
        assertEquals(151, recovered.categories.sumOf { it.templates.size })
        assertTrue(recovered.issues.isEmpty())
        assertFalse(recovered.isLoading)
    }

    @Test
    fun storageFailureDoesNotHideServerCatalog() = runBlocking {
        val result = MergedChatTemplateRepository(FakeCatalogRepository(listOf(template("remote", "Plans"))),
            FakeLocalStore(failRead = true)).categories().last()
        assertEquals("remote", result.categories.single().templates.single().id)
        assertEquals(setOf(ChatTemplateLoadIssue.LOCAL_STORAGE), result.issues)
    }

    @Test
    fun cancellationIsNotReportedAsAnOfflineCatalog(): Unit = runBlocking {
        val catalog = FakeCatalogRepository().also { it.cancel = true }
        assertFailsWith<CancellationException> {
            MergedChatTemplateRepository(catalog, FakeLocalStore()).categories().toList()
        }
    }

    @Test
    fun repeatedFullPageCannotLoopForeverOrDuplicateTemplates() = runBlocking {
        val catalog = FakeCatalogRepository((0 until 100).map { template("remote-$it", "Plans") })
            .also { it.ignoreOffset = true }
        val result = MergedChatTemplateRepository(catalog, FakeLocalStore()).categories().last()
        assertEquals(listOf(0, 100), catalog.offsets)
        assertEquals(100, result.categories.single().templates.size)
        assertEquals(setOf(ChatTemplateLoadIssue.SERVER_CATALOG), result.issues)
        assertFalse(result.isLoading)
    }

    @Test
    fun categoriesMergeRemoteTemplatesWithLocalTemplatesAndEmptyCategories() = runBlocking {
        val catalog = FakeCatalogRepository(listOf(template("remote", "Plans")))
        val repository = MergedChatTemplateRepository(
            catalog = catalog,
            local = FakeLocalStore(
                templates = listOf(ChatTemplate("local", "My plan", "", "Plans", true)),
                categories = listOf("Personal"),
            ),
        )

        val categories = repository.categories().last().categories

        assertEquals(listOf("Plans", "Personal"), categories.map { it.name })
        assertEquals(listOf("remote", "local"), categories.first().templates.map { it.id })
        assertFalse(categories.first().isLocal)
        assertTrue(categories.last().isLocal)
        assertTrue(categories.last().templates.isEmpty())
        assertEquals(100, catalog.requestedLimit)
    }

    @Test
    fun creatingTemplatePersistsItAndItsCategory() = runBlocking {
        val local = FakeLocalStore()
        val repository = MergedChatTemplateRepository(FakeCatalogRepository(), local)

        repository.createTemplate(ChatTemplateDraft("  Idea  ", " Description ", " Notes "))

        assertEquals(listOf("Notes"), repository.categories().last().categories.map { it.name })
        assertEquals("Idea", local.templates.single().title)
        assertEquals("Description", local.templates.single().description)
        assertEquals("Notes", local.templates.single().category)
        assertTrue(local.templates.single().isLocal)
    }

    @Test
    fun concurrentWritesPreserveAllCategoriesAndTemplates() = runBlocking {
        val local = FakeLocalStore(yieldOnRead = true)
        val repository = MergedChatTemplateRepository(FakeCatalogRepository(), local)

        coroutineScope {
            repeat(10) { index ->
                launch { repository.createCategory("Category $index") }
                launch { repository.createTemplate(ChatTemplateDraft("Template $index", "", "Notes")) }
            }
        }

        assertEquals(10, local.categories.distinct().size)
        assertEquals(10, local.templates.map { it.title }.distinct().size)
    }

    @Test
    fun savingTemplateDoesNotRequireASecondCategoryWrite() = runBlocking {
        val local = FakeLocalStore(failCategorySave = true)
        val repository = MergedChatTemplateRepository(FakeCatalogRepository(), local)

        repository.createTemplate(ChatTemplateDraft("Idea", "", "Notes"))

        assertEquals(listOf("Notes"), repository.categories().last().categories.map { it.name })
        assertEquals(1, local.templates.size)
    }

    @Test
    fun failedTemplateWriteLeavesExistingDataIntact() = runBlocking {
        val existing = ChatTemplate("old", "Old", "", "Notes", true)
        val local = FakeLocalStore(templates = listOf(existing), failTemplateSave = true)
        val repository = MergedChatTemplateRepository(FakeCatalogRepository(), local)

        assertFailsWith<IllegalStateException> {
            repository.createTemplate(ChatTemplateDraft("Idea", "", "Notes"))
        }

        assertEquals(listOf(existing), local.templates)
    }

    private fun template(id: String, category: String) = TemplateSummary(id, id, "", category, id)
}

private class FakeCatalogRepository(
    private val templates: List<TemplateSummary> = emptyList(),
) : CatalogRepository {
    var requestedLimit: Int? = null
    val offsets = mutableListOf<Int>()
    var failAtOffset: Int? = null
    var cancel = false
    var ignoreOffset = false

    override suspend fun listTemplates(limit: Int, offset: Int): TemplatePage {
        requestedLimit = limit
        offsets += offset
        if (cancel) throw CancellationException()
        check(offset != failAtOffset)
        return TemplatePage(templates.drop(if (ignoreOffset) 0 else offset).take(limit), limit, offset)
    }

    override suspend fun getTemplate(versionId: String): TemplateDetails = error("Not used")
    override suspend fun composePrompt(versionId: String, parameters: Map<String, String>): ComposedPrompt = error("Not used")
}

private class FakeLocalStore(
    var templates: List<ChatTemplate> = emptyList(),
    var categories: List<String> = emptyList(),
    val yieldOnRead: Boolean = false,
    val failCategorySave: Boolean = false,
    val failTemplateSave: Boolean = false,
    val failRead: Boolean = false,
) : LocalChatTemplateStore {
    override suspend fun read(): List<ChatTemplate> {
        check(!failRead)
        val snapshot = templates
        if (yieldOnRead) yield()
        return snapshot
    }
    override suspend fun save(templates: List<ChatTemplate>) {
        check(!failTemplateSave)
        this.templates = templates
    }
    override suspend fun readCategories(): List<String> {
        val snapshot = categories
        if (yieldOnRead) yield()
        return snapshot
    }
    override suspend fun saveCategories(categories: List<String>) {
        check(!failCategorySave)
        this.categories = categories
    }
}
