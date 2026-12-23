package org.example.project.chat.presentation

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.example.project.chat.domain.ChatTemplate
import org.example.project.chat.domain.ChatTemplateCategory
import org.example.project.chat.domain.ChatTemplateDraft
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import org.example.project.chat.domain.ChatTemplateSnapshot
import org.example.project.chat.domain.ChatTemplateLoadIssue
import org.example.project.chat.domain.ChatTemplateRepository
import org.example.project.chat.domain.GenerationContext
import org.example.project.chat.domain.GenerationResult
import org.example.project.chat.domain.GenerationRepository
import org.example.project.chat.domain.GenerationRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChatComponentTest {
    @Test
    fun modelBusyShowsSafeMessageAndKeepsRequestForManualRetry() {
        val requests = mutableListOf<GenerationRequest>()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), dispatcher = Dispatchers.Unconfined,
            generation = GenerationRepository {
                requests += it
                throw org.example.project.chat.domain.GenerationException(org.example.project.chat.domain.GenerationException.Reason.MODEL_BUSY)
            })
        component.onIntent(ChatIntent.ChangeDraft("Question"))
        component.onIntent(ChatIntent.Send)
        assertEquals(1, requests.size)
        assertEquals(requests.single(), component.state.value.failedGeneration)
        assertTrue(component.state.value.generationError.orEmpty().contains("перегружен"))
        assertEquals(false, component.state.value.generating)
        component.onIntent(ChatIntent.RetryGeneration)
        assertEquals(2, requests.size)
        assertEquals(1, component.state.value.messages.size)
    }

    @Test
    fun localSnapshotIsUsableDuringLoadingAndPartialWarningCanBeRetried() {
        val gate = CompletableDeferred<Unit>()
        val local = ChatTemplateCategory("Local", listOf(ChatTemplate("local", "Tutor", "Instruction", "Local", true)), true)
        var loads = 0
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), dispatcher = Dispatchers.Unconfined,
            templates = object : ChatTemplateRepository {
                override fun categories() = flow {
                    loads++
                    emit(ChatTemplateSnapshot(listOf(local), isLoading = true))
                    if (loads == 1) {
                        gate.await()
                        emit(ChatTemplateSnapshot(listOf(local), issues = setOf(ChatTemplateLoadIssue.SERVER_CATALOG)))
                    } else {
                        emit(ChatTemplateSnapshot(listOf(local, ChatTemplateCategory("Remote", emptyList(), false))))
                    }
                }
                override suspend fun createCategory(name: String) = Unit
                override suspend fun createTemplate(draft: ChatTemplateDraft) = Unit
            })
        assertTrue(component.state.value.templatesLoading)
        assertEquals(listOf(local), component.state.value.templateCategories)
        component.onIntent(ChatIntent.SelectCategory("Local"))
        component.onIntent(ChatIntent.SelectTemplate("local"))
        component.onIntent(ChatIntent.UseSelectedTemplate)
        assertEquals(GenerationContext(localPrompt = "Instruction"), component.state.value.generationContext)
        component.onIntent(ChatIntent.ShowTemplateForm)
        component.onIntent(ChatIntent.ChangeTemplateTitle("Unfinished"))
        gate.complete(Unit)
        assertEquals(false, component.state.value.templatesLoading)
        assertTrue(component.state.value.templatesError != null)
        assertEquals("local", component.state.value.selectedTemplate?.id)
        component.onIntent(ChatIntent.RetryTemplates)
        assertEquals(null, component.state.value.templatesError)
        assertEquals(listOf("Local", "Remote"), component.state.value.templateCategories.map { it.name })
        assertEquals("Unfinished", component.state.value.templateTitleDraft)
        assertEquals("Local", component.state.value.selectedCategory)
    }

    @Test
    fun modelIsUnknownUntilResponseAndEachAnswerKeepsItsModel() {
        var attempt = 0
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), dispatcher = Dispatchers.Unconfined,
            generation = GenerationRepository {
                attempt++
                if (attempt == 3) error("offline")
                GenerationResult("Answer $attempt", "provider/model-$attempt")
            })
        assertEquals(null, component.state.value.model)
        for (i in 1..2) {
            component.onIntent(ChatIntent.ChangeDraft("Question $i"))
            component.onIntent(ChatIntent.Send)
            assertEquals("provider/model-$i", component.state.value.model)
        }
        val answers = component.state.value.messages.filterIsInstance<ChatMessage.Assistant>()
        assertEquals(listOf("provider/model-1", "provider/model-2"), answers.map { it.model })
        component.onIntent(ChatIntent.ChangeDraft("Fails"))
        component.onIntent(ChatIntent.Send)
        assertEquals("provider/model-2", component.state.value.model)
        assertEquals(answers, component.state.value.messages.filterIsInstance<ChatMessage.Assistant>())
    }

    @Test
    fun applyingLocalTemplateAfterFailureKeepsErrorAndRetryContext() {
        val requests = mutableListOf<GenerationRequest>()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), dispatcher = Dispatchers.Unconfined,
            generation = GenerationRepository { requests += it; if (requests.size == 1) error("offline"); GenerationResult("Answer", "test-model") },
            templates = object : ChatTemplateRepository {
                override fun categories() = flowOf(ChatTemplateSnapshot(listOf(ChatTemplateCategory("Local", listOf(
                    ChatTemplate("valid", "Tutor", "Be concise", "Local", true),
                    ChatTemplate("invalid", "Empty", "", "Local", true),
                ), true))))
                override suspend fun createCategory(name: String) = Unit
                override suspend fun createTemplate(draft: ChatTemplateDraft) = Unit
            })
        component.onIntent(ChatIntent.ChangeDraft("Question"))
        component.onIntent(ChatIntent.Send)
        val originalError = component.state.value.generationError
        assertTrue(originalError != null)
        for (id in listOf("invalid", "valid")) {
            component.onIntent(ChatIntent.SelectTemplate(id))
            component.onIntent(ChatIntent.UseSelectedTemplate)
            assertEquals(originalError, component.state.value.generationError)
        }
        component.onIntent(ChatIntent.RetryGeneration)
        assertEquals(listOf(GenerationRequest(message = "Question"), GenerationRequest(message = "Question")), requests)
        assertEquals(GenerationContext(localPrompt = "Be concise"), component.state.value.generationContext)
        assertEquals(null, component.state.value.generationError)
    }

    @Test
    fun retriesOriginalRequestInEveryModeAfterInstructionAndDraftChange() {
        val modes = listOf(null, GenerationContext(localPrompt = "Be concise"), GenerationContext("v1", mapOf("topic" to "KMP")))
        for (mode in modes) {
            val requests = mutableListOf<GenerationRequest>()
            val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()),
                dispatcher = Dispatchers.Unconfined, generation = GenerationRepository {
                    requests += it
                    if (requests.size == 1) error("offline")
                    GenerationResult("Answer", "test-model")
                })
            component.applyPrompt("Original", mode)
            component.onIntent(ChatIntent.Send)
            component.onIntent(ChatIntent.ClearTemplateInstruction)
            component.onIntent(ChatIntent.ChangeDraft("Next"))
            assertTrue(component.state.value.generationError != null)
            component.onIntent(ChatIntent.RetryGeneration)
            assertEquals(listOf(GenerationRequest(mode, "Original"), GenerationRequest(mode, "Original")), requests)
            assertEquals("Next", component.state.value.draft)
            assertEquals(2, component.state.value.messages.size)
            component.onIntent(ChatIntent.Send)
            assertEquals(GenerationRequest(message = "Next"), requests.last())
        }
    }

    @Test
    fun invalidLocalInstructionPreservesAppliedServerTemplateAndDraft() {
        for (instruction in listOf("", " ", "x".repeat(12001))) {
            val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), dispatcher = Dispatchers.Unconfined,
                templates = object : ChatTemplateRepository {
                    override fun categories() = flowOf(ChatTemplateSnapshot(listOf(ChatTemplateCategory("Local", listOf(
                        ChatTemplate("local", "Tutor", instruction, "Local", true),
                    ), true))))
                    override suspend fun createCategory(name: String) = Unit
                    override suspend fun createTemplate(draft: ChatTemplateDraft) = Unit
                })
            val previous = GenerationContext("server", mapOf("topic" to "KMP"))
            component.applyPrompt("Question", previous)
            component.onIntent(ChatIntent.SelectTemplate("local"))
            component.onIntent(ChatIntent.UseSelectedTemplate)
            assertEquals(previous, component.state.value.generationContext)
            assertEquals("Question", component.state.value.draft)
            assertTrue(component.state.value.generationError != null)
            component.onIntent(ChatIntent.ClearTemplateInstruction)
            assertEquals(null, component.state.value.generationError)
            assertEquals(null, component.state.value.generationContext)
        }
    }

    @Test
    fun creatingLocalTemplateValidatesInstructionWithoutLosingInput() {
        val repository = RecordingTemplateRepository()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)
        component.onIntent(ChatIntent.ShowTemplateForm)
        component.onIntent(ChatIntent.ChangeTemplateTitle("Tutor"))
        for (instruction in listOf(" ", "x".repeat(12001))) {
            component.onIntent(ChatIntent.ChangeTemplateDescription(instruction))
            component.onIntent(ChatIntent.CreateTemplate)
            assertTrue(repository.createdTemplates.isEmpty())
            assertTrue(component.state.value.templateFormVisible)
            assertEquals(instruction, component.state.value.templateDescriptionDraft)
            assertTrue(component.state.value.templateFormError != null)
        }
        component.onIntent(ChatIntent.ChangeTemplateDescription("Explain step by step"))
        component.onIntent(ChatIntent.CreateTemplate)
        assertEquals(listOf(ChatTemplateDraft("Tutor", "Explain step by step", "Ideas")), repository.createdTemplates)
    }

    @Test
    fun dismissingFailedGenerationAllowsNewMessageWithoutDuplicate() {
        var fail = true
        val requests = mutableListOf<GenerationRequest>()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), dispatcher = Dispatchers.Unconfined,
            generation = GenerationRepository { requests += it; if (fail) error("offline"); GenerationResult("Answer", "test-model") })
        component.onIntent(ChatIntent.ChangeDraft("First"))
        component.onIntent(ChatIntent.Send)
        component.onIntent(ChatIntent.ChangeDraft("Next"))
        component.onIntent(ChatIntent.DismissGenerationFailure)
        fail = false
        component.onIntent(ChatIntent.Send)
        assertEquals(listOf(GenerationRequest(message = "First"), GenerationRequest(message = "Next")), requests)
        assertEquals(listOf(ChatMessage.User("First"), ChatMessage.User("Next"), ChatMessage.Assistant("Answer", "test-model")), component.state.value.messages)
    }

    @Test
    fun applyingPromptToEmptyDraftDoesNotSendMessage() {
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()))
        val messages = component.state.value.messages

        component.applyPrompt("A composed prompt")

        assertEquals("A composed prompt", component.state.value.draft)
        assertEquals(messages, component.state.value.messages)
        assertEquals(null, component.state.value.pendingPrompt)
    }

    @Test
    fun replacingExistingDraftRequiresConfirmationAndCanBeCancelled() {
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()))
        component.onIntent(ChatIntent.ChangeDraft("Original"))
        val messages = component.state.value.messages

        component.applyPrompt("New prompt")
        assertEquals("Original", component.state.value.draft)
        assertEquals("New prompt", component.state.value.pendingPrompt)
        component.onIntent(ChatIntent.CancelDraftReplacement)
        assertEquals("Original", component.state.value.draft)
        assertEquals(null, component.state.value.pendingPrompt)

        component.applyPrompt("New prompt")
        component.onIntent(ChatIntent.ConfirmDraftReplacement)
        assertEquals("New prompt", component.state.value.draft)
        assertEquals(null, component.state.value.pendingPrompt)
        assertEquals(messages, component.state.value.messages)
    }

    @Test
    fun onlySelectedServerTemplatesCanOpenParameterForm() {
        val opened = mutableListOf<String>()
        val component = ChatComponent(
            DefaultComponentContext(LifecycleRegistry()),
            onUseTemplate = { opened += it },
            templates = object : ChatTemplateRepository {
                override fun categories() = flowOf(ChatTemplateSnapshot(listOf(ChatTemplateCategory("Ideas", listOf(
                    ChatTemplate("remote", "Remote", "", "Ideas", false),
                    ChatTemplate("local", "Local", "", "Ideas", true),
                ), false))))
                override suspend fun createCategory(name: String) = Unit
                override suspend fun createTemplate(draft: ChatTemplateDraft) = Unit
            },
            dispatcher = Dispatchers.Unconfined,
        )

        component.onIntent(ChatIntent.UseSelectedTemplate)
        component.onIntent(ChatIntent.SelectTemplate("local"))
        component.onIntent(ChatIntent.UseSelectedTemplate)
        assertTrue(opened.isEmpty())
        component.onIntent(ChatIntent.SelectTemplate("remote"))
        component.onIntent(ChatIntent.UseSelectedTemplate)
        assertEquals(listOf("remote"), opened)
    }

    @Test
    fun blankPromptDoesNotChangeDraft() {
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()))
        component.onIntent(ChatIntent.ChangeDraft("Original"))

        component.applyPrompt("  ")

        assertEquals("Original", component.state.value.draft)
        assertEquals(null, component.state.value.pendingPrompt)
    }

    @Test
    fun sendGeneratesAnswerAndClearsDraft() {
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()),
            dispatcher = Dispatchers.Unconfined, generation = GenerationRepository { GenerationResult("Ответ", "test-model") })
        component.applyPrompt("Промпт", GenerationContext("v1", emptyMap()))

        component.onIntent(ChatIntent.ChangeDraft("Привет"))
        component.onIntent(ChatIntent.Send)

        assertEquals("", component.state.value.draft)
        assertEquals(listOf(ChatMessage.User("Привет"), ChatMessage.Assistant("Ответ", "test-model")), component.state.value.messages)
    }

    @Test
    fun missingGenerationRepositoryPreservesUnsentDraft() {
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()))
        component.onIntent(ChatIntent.ChangeDraft("Question"))
        component.onIntent(ChatIntent.Send)
        assertEquals("Question", component.state.value.draft)
        assertTrue(component.state.value.messages.isEmpty())
        assertTrue(component.state.value.generationError != null)
    }

    @Test
    fun ordinaryChatDoesNotRequireTemplate() {
        var sent: GenerationRequest? = null
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()),
            dispatcher = Dispatchers.Unconfined, generation = GenerationRepository { sent = it; GenerationResult("Answer", "test-model") })
        component.onIntent(ChatIntent.ChangeDraft("Question"))
        component.onIntent(ChatIntent.Send)
        assertEquals(GenerationRequest(message = "Question"), sent)
        assertEquals(listOf(ChatMessage.User("Question"), ChatMessage.Assistant("Answer", "test-model")), component.state.value.messages)
    }

    @Test
    fun localInstructionKeepsUserDraftAndCanBeRemoved() {
        val requests = mutableListOf<GenerationRequest>()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()),
            dispatcher = Dispatchers.Unconfined,
            generation = GenerationRepository { requests += it; GenerationResult("Answer", "test-model") },
            templates = object : ChatTemplateRepository {
                override fun categories() = flowOf(ChatTemplateSnapshot(listOf(ChatTemplateCategory("Local", listOf(
                    ChatTemplate("local", "Tutor", "Explain step by step", "Local", true),
                ), true))))
                override suspend fun createCategory(name: String) = Unit
                override suspend fun createTemplate(draft: ChatTemplateDraft) = Unit
            })
        component.onIntent(ChatIntent.ChangeDraft("Question"))
        component.onIntent(ChatIntent.SelectTemplate("local"))
        component.onIntent(ChatIntent.UseSelectedTemplate)
        assertEquals("Question", component.state.value.draft)
        assertEquals("Tutor", component.state.value.appliedTemplateTitle)
        component.onIntent(ChatIntent.Send)
        assertEquals(GenerationRequest(GenerationContext(localPrompt = "Explain step by step"), "Question"), requests.single())
        component.onIntent(ChatIntent.ClearTemplateInstruction)
        component.onIntent(ChatIntent.ChangeDraft("Another question"))
        component.onIntent(ChatIntent.Send)
        assertEquals(null, requests.last().context)
        assertEquals(null, component.state.value.appliedTemplateTitle)
    }

    @Test
    fun failureRetryKeepsOriginalRequestAndDoesNotDuplicateUserMessage() {
        val gate = CompletableDeferred<String>()
        val requests = mutableListOf<GenerationRequest>()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), dispatcher = Dispatchers.Unconfined,
            generation = GenerationRepository {
                requests += it
                if (requests.size == 1) error("offline")
                GenerationResult(gate.await(), "test-model")
            })
        val original = GenerationContext("v1", mapOf("topic" to "Kotlin"))
        component.applyPrompt("Question", original)
        component.onIntent(ChatIntent.Send)
        assertEquals(1, component.state.value.messages.size)
        component.onIntent(ChatIntent.ChangeDraft("Next"))
        component.onIntent(ChatIntent.RetryGeneration)
        component.onIntent(ChatIntent.RetryGeneration)
        component.onIntent(ChatIntent.Send)
        assertEquals(2, requests.size)
        assertEquals(requests.first(), requests.last())
        assertEquals(original, requests.last().context)
        assertTrue(component.state.value.generating)
        gate.complete("Answer")
        assertEquals("Next", component.state.value.draft)
        assertEquals(listOf(ChatMessage.User("Question"), ChatMessage.Assistant("Answer", "test-model")), component.state.value.messages)
        assertEquals(false, component.state.value.generating)
    }

    @Test
    fun cancellingReplacementKeepsOriginalGenerationParameters() {
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()))
        val original = GenerationContext("v1", mapOf("topic" to "First"))
        val replacement = GenerationContext("v2", mapOf("topic" to "Second"))
        component.applyPrompt("First", original)
        component.applyPrompt("Second", replacement)
        component.onIntent(ChatIntent.CancelDraftReplacement)
        assertEquals(original, component.state.value.generationContext)
        component.applyPrompt("Second", replacement)
        component.onIntent(ChatIntent.ConfirmDraftReplacement)
        assertEquals(replacement, component.state.value.generationContext)
    }

    @Test
    fun destroyingComponentCancelsGeneration() {
        val lifecycle = LifecycleRegistry()
        lifecycle.onCreate()
        val gate = CompletableDeferred<String>()
        val component = ChatComponent(DefaultComponentContext(lifecycle), dispatcher = Dispatchers.Unconfined,
            generation = GenerationRepository { GenerationResult(gate.await(), "test-model") })
        component.applyPrompt("Question", GenerationContext("v1", emptyMap()))
        component.onIntent(ChatIntent.Send)
        lifecycle.onDestroy()
        gate.complete("Late answer")
        assertEquals(listOf(ChatMessage.User("Question")), component.state.value.messages)
    }

    @Test
    fun selectingCategoryAndTemplateUpdatesState() = runBlocking {
        val component = ChatComponent(
            DefaultComponentContext(LifecycleRegistry()),
            templates = FakeTemplateRepository,
            dispatcher = Dispatchers.Unconfined,
        )

        component.onIntent(ChatIntent.SelectCategory("Ideas"))
        component.onIntent(ChatIntent.SelectTemplate("idea"))

        assertEquals("Ideas", component.state.value.selectedCategory)
        assertEquals("idea", component.state.value.selectedTemplate?.id)
        component.onIntent(ChatIntent.SelectCategory("Other"))
        assertEquals(null, component.state.value.selectedTemplate)
    }

    @Test
    fun blankCategoryShowsValidationError() {
        val component = ChatComponent(
            DefaultComponentContext(LifecycleRegistry()),
            templates = FakeTemplateRepository,
            dispatcher = Dispatchers.Unconfined,
        )

        component.onIntent(ChatIntent.CreateCategory)

        assertEquals("Введите название категории.", component.state.value.templateFormError)
        assertEquals(null, component.state.value.templatesError)
    }

    @Test
    fun creatingCategorySelectsItAfterReload() = runBlocking {
        val repository = RecordingTemplateRepository()
        val component = ChatComponent(
            DefaultComponentContext(LifecycleRegistry()),
            templates = repository,
            dispatcher = Dispatchers.Unconfined,
        )

        component.onIntent(ChatIntent.ChangeCategoryDraft("Personal"))
        component.onIntent(ChatIntent.CreateCategory)

        assertEquals(listOf("Personal"), repository.createdCategories)
        assertEquals("Personal", component.state.value.selectedCategory)
    }

    @Test
    fun retryClearsLoadErrorWhenRepositoryRecovers() = runBlocking {
        val repository = RecordingTemplateRepository(failNextLoad = true)
        val component = ChatComponent(
            DefaultComponentContext(LifecycleRegistry()),
            templates = repository,
            dispatcher = Dispatchers.Unconfined,
        )

        assertTrue(component.state.value.templatesError != null)
        component.onIntent(ChatIntent.RetryTemplates)

        assertEquals(null, component.state.value.templatesError)
        assertEquals("Ideas", component.state.value.templateCategories.single().name)
    }

    @Test
    fun categorySaveBlocksEditsAndRepeatedSubmit() {
        val gate = CompletableDeferred<Unit>()
        val repository = RecordingTemplateRepository(saveGate = gate)
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)

        component.onIntent(ChatIntent.ChangeCategoryDraft("First"))
        component.onIntent(ChatIntent.CreateCategory)
        component.onIntent(ChatIntent.ChangeCategoryDraft("Next"))
        component.onIntent(ChatIntent.CreateCategory)
        assertEquals("First", component.state.value.categoryDraft)
        gate.complete(Unit)

        assertEquals(listOf("First"), repository.createdCategories)
        assertEquals("", component.state.value.categoryDraft)
        assertEquals("First", component.state.value.templateCategoryDraft)
        assertEquals(false, component.state.value.creatingCategory)
        assertEquals(false, component.state.value.categorySaving)
    }

    @Test
    fun templateSaveBlocksDuplicateSubmitAndFormEdits() {
        val gate = CompletableDeferred<Unit>()
        val repository = RecordingTemplateRepository(saveGate = gate)
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)
        component.onIntent(ChatIntent.SelectCategory("Ideas"))
        component.onIntent(ChatIntent.SelectTemplate("idea"))
        assertEquals("idea", component.state.value.selectedTemplate?.id)
        component.onIntent(ChatIntent.ShowTemplateForm)
        component.onIntent(ChatIntent.ChangeTemplateTitle("Idea"))
        component.onIntent(ChatIntent.ChangeTemplateDescription("Instruction"))
        component.onIntent(ChatIntent.ChangeTemplateCategory("Notes"))
        component.onIntent(ChatIntent.CreateTemplate)

        component.onIntent(ChatIntent.ChangeTemplateTitle("Changed"))
        component.onIntent(ChatIntent.SetCreatingCategory(true))
        component.onIntent(ChatIntent.HideTemplateForm)
        component.onIntent(ChatIntent.CreateTemplate)
        assertEquals("Idea", component.state.value.templateTitleDraft)
        assertEquals(false, component.state.value.creatingCategory)
        assertTrue(component.state.value.templateFormVisible)
        gate.complete(Unit)

        assertEquals(listOf(ChatTemplateDraft("Idea", "Instruction", "Notes")), repository.createdTemplates)
        assertEquals(false, component.state.value.templateFormVisible)
        assertEquals(false, component.state.value.templateSaving)
        assertEquals("Notes", component.state.value.selectedCategory)
        assertEquals(null, component.state.value.selectedTemplate)
    }

    @Test
    fun templateSaveFailurePreservesDraftForRetry() {
        val repository = RecordingTemplateRepository(failTemplateSave = true)
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)
        component.onIntent(ChatIntent.ShowTemplateForm)
        component.onIntent(ChatIntent.ChangeTemplateTitle("Idea"))
        component.onIntent(ChatIntent.ChangeTemplateDescription("Instruction"))
        component.onIntent(ChatIntent.ChangeTemplateCategory("Notes"))

        component.onIntent(ChatIntent.CreateTemplate)

        assertEquals("Idea", component.state.value.templateTitleDraft)
        assertTrue(component.state.value.templateFormVisible)
        assertEquals(false, component.state.value.templateSaving)
        assertEquals("Не удалось сохранить шаблон.", component.state.value.templateFormError)
        assertEquals(null, component.state.value.templatesError)
    }

    @Test
    fun openingSheetUsesSelectedCategoryAndPreservesDraftWhenReopened() {
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = FakeTemplateRepository, dispatcher = Dispatchers.Unconfined)
        component.onIntent(ChatIntent.SelectCategory("Ideas"))
        component.onIntent(ChatIntent.ShowTemplateForm)
        assertEquals("Ideas", component.state.value.templateCategoryDraft)
        assertEquals(false, component.state.value.creatingCategory)

        component.onIntent(ChatIntent.ChangeTemplateTitle("Draft"))
        component.onIntent(ChatIntent.ChangeTemplateDescription("Description"))
        component.onIntent(ChatIntent.SetCreatingCategory(true))
        component.onIntent(ChatIntent.ChangeCategoryDraft("Personal"))
        component.onIntent(ChatIntent.HideTemplateForm)
        assertEquals(false, component.state.value.templateFormVisible)
        component.onIntent(ChatIntent.ShowTemplateForm)

        assertEquals("Draft", component.state.value.templateTitleDraft)
        assertEquals("Description", component.state.value.templateDescriptionDraft)
        assertEquals("Personal", component.state.value.categoryDraft)
        assertEquals(true, component.state.value.creatingCategory)
    }

    @Test
    fun emptyCatalogStartsWithNewCategoryAndSavesTemplateInOneOperation() {
        val repository = RecordingTemplateRepository(includeServerTemplates = false)
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)
        component.onIntent(ChatIntent.ShowTemplateForm)
        assertEquals(true, component.state.value.creatingCategory)
        component.onIntent(ChatIntent.ChangeTemplateTitle("First"))
        component.onIntent(ChatIntent.ChangeTemplateDescription("Description"))
        component.onIntent(ChatIntent.ChangeCategoryDraft(" Personal "))

        component.onIntent(ChatIntent.CreateTemplate)

        assertEquals(listOf(ChatTemplateDraft("First", "Description", "Personal")), repository.createdTemplates)
        assertTrue(repository.createdCategories.isEmpty())
        assertEquals("Personal", component.state.value.selectedCategory)
        assertEquals("Personal", component.state.value.templateCategories.single().name)
        assertEquals(false, component.state.value.templateFormVisible)
        assertEquals("", component.state.value.categoryDraft)
    }

    @Test
    fun creatingOnlyCategoryKeepsSheetAndTemplateDraftThenSavesToThatCategory() {
        val repository = RecordingTemplateRepository()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)
        component.onIntent(ChatIntent.ShowTemplateForm)
        component.onIntent(ChatIntent.ChangeTemplateTitle("First"))
        component.onIntent(ChatIntent.ChangeTemplateDescription("Description"))
        component.onIntent(ChatIntent.SetCreatingCategory(true))
        component.onIntent(ChatIntent.ChangeCategoryDraft("Personal"))

        component.onIntent(ChatIntent.CreateCategory)

        assertEquals(true, component.state.value.templateFormVisible)
        assertEquals("First", component.state.value.templateTitleDraft)
        assertEquals("Description", component.state.value.templateDescriptionDraft)
        assertEquals("Personal", component.state.value.templateCategoryDraft)
        assertEquals(false, component.state.value.creatingCategory)
        component.onIntent(ChatIntent.CreateTemplate)
        assertEquals(listOf(ChatTemplateDraft("First", "Description", "Personal")), repository.createdTemplates)
    }

    @Test
    fun formErrorsRemainSeparateFromCatalogLoadErrors() {
        val repository = RecordingTemplateRepository(failNextLoad = true, failTemplateSave = true)
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)
        val loadError = component.state.value.templatesError
        assertTrue(loadError != null)
        component.onIntent(ChatIntent.ShowTemplateForm)
        component.onIntent(ChatIntent.ChangeTemplateTitle("First"))
        component.onIntent(ChatIntent.ChangeTemplateDescription("Instruction"))
        component.onIntent(ChatIntent.ChangeCategoryDraft("Personal"))
        component.onIntent(ChatIntent.CreateTemplate)
        assertEquals(loadError, component.state.value.templatesError)
        assertEquals("Не удалось сохранить шаблон.", component.state.value.templateFormError)

        component.onIntent(ChatIntent.RetryTemplates)
        assertEquals(null, component.state.value.templatesError)
        assertEquals("Не удалось сохранить шаблон.", component.state.value.templateFormError)
    }

    @Test
    fun invalidInstructionIsRejectedBeforeSavingAndFormStaysEditable() {
        val repository = RecordingTemplateRepository()
        val component = ChatComponent(DefaultComponentContext(LifecycleRegistry()), templates = repository, dispatcher = Dispatchers.Unconfined)
        component.onIntent(ChatIntent.ShowTemplateForm)
        component.onIntent(ChatIntent.ChangeTemplateTitle("Tutor"))
        component.onIntent(ChatIntent.ChangeTemplateCategory("Ideas"))
        for (instruction in listOf(" ", "x".repeat(12001))) {
            component.onIntent(ChatIntent.ChangeTemplateDescription(instruction))
            component.onIntent(ChatIntent.CreateTemplate)
            assertTrue(repository.createdTemplates.isEmpty())
            assertTrue(component.state.value.templateFormVisible)
            assertEquals(instruction, component.state.value.templateDescriptionDraft)
            assertTrue(component.state.value.templateFormError != null)
        }
        component.onIntent(ChatIntent.ChangeTemplateDescription("Explain clearly"))
        component.onIntent(ChatIntent.CreateTemplate)
        assertEquals("Explain clearly", repository.createdTemplates.single().description)
    }
}

private object FakeTemplateRepository : ChatTemplateRepository {
    override fun categories() = flowOf(ChatTemplateSnapshot(listOf(
        ChatTemplateCategory("Ideas", listOf(ChatTemplate("idea", "Idea", "", "Ideas", false)), false),
    )))

    override suspend fun createCategory(name: String) = Unit
    override suspend fun createTemplate(draft: ChatTemplateDraft) = Unit
}

private class RecordingTemplateRepository(
    private var failNextLoad: Boolean = false,
    private val saveGate: CompletableDeferred<Unit>? = null,
    private val failTemplateSave: Boolean = false,
    private val includeServerTemplates: Boolean = true,
) : ChatTemplateRepository {
    val createdCategories = mutableListOf<String>()
    val createdTemplates = mutableListOf<ChatTemplateDraft>()

    override fun categories() = flow { emit(ChatTemplateSnapshot(loadCategories())) }

    private suspend fun loadCategories(): List<ChatTemplateCategory> {
        if (failNextLoad) {
            failNextLoad = false
            error("Temporary failure")
        }
        return createdCategories.map { ChatTemplateCategory(it, emptyList(), true) } +
            createdTemplates.groupBy { it.category }.map { (category, drafts) ->
                ChatTemplateCategory(category, drafts.mapIndexed { index, draft ->
                    ChatTemplate("local-$index", draft.title, draft.description, category, true)
                }, true)
            } + if (includeServerTemplates) FakeTemplateRepository.categories().first().categories else emptyList()
    }

    override suspend fun createCategory(name: String) {
        saveGate?.await()
        createdCategories += name
    }
    override suspend fun createTemplate(draft: ChatTemplateDraft) {
        saveGate?.await()
        check(!failTemplateSave)
        createdTemplates += draft
    }
}
