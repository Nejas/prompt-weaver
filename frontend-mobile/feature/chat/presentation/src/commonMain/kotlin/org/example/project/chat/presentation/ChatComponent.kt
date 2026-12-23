package org.example.project.chat.presentation

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.lifecycle.doOnDestroy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.example.project.chat.domain.ChatTemplateRepository
import org.example.project.chat.domain.ChatTemplateDraft
import org.example.project.chat.domain.ChatTemplateLoadIssue
import org.example.project.chat.domain.GenerationContext
import org.example.project.chat.domain.GenerationRequest
import org.example.project.chat.domain.GenerationRepository
import org.example.project.chat.domain.GenerationException
import org.example.project.chat.domain.ChatHistoryRepository

class ChatComponent(
    context: ComponentContext,
    private val onProfile: () -> Unit = {},
    private val onSettings: () -> Unit = {},
    private val templates: ChatTemplateRepository? = null,
    dispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val onUseTemplate: (String) -> Unit = {},
    private val generation: GenerationRepository? = null,
    history: ChatHistoryRepository? = null,
    shouldSaveHistory: () -> Boolean = { false },
) : ComponentContext by context {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow(ChatState())
    val state = mutableState.asStateFlow()
    private var templatesJob: Job? = null
    private val historySession = history?.let {
        ChatHistorySession(scope, it, shouldSaveHistory,
            onRestore = { previous ->
                mutableState.value = state.value.copy(
                    messages = previous + state.value.messages,
                    model = state.value.model ?: previous.filterIsInstance<ChatMessage.Assistant>().lastOrNull()?.model,
                )
            },
            onStatus = { loading, error ->
                mutableState.value = state.value.copy(historyLoading = loading, historyError = error)
            },
        )
    }

    init { lifecycle.doOnDestroy { scope.cancel() }; historySession?.start(); loadTemplates() }

    fun onIntent(intent: ChatIntent) {
        if ((state.value.templateSaving || state.value.categorySaving) && (
            intent is ChatIntent.ChangeTemplateTitle || intent is ChatIntent.ChangeTemplateDescription ||
                intent is ChatIntent.ChangeTemplateCategory || intent is ChatIntent.SelectCategory ||
                intent is ChatIntent.ChangeCategoryDraft || intent is ChatIntent.SetCreatingCategory ||
                intent == ChatIntent.ShowTemplateForm || intent == ChatIntent.HideTemplateForm ||
                intent == ChatIntent.CreateTemplate || intent == ChatIntent.CreateCategory
            )) return
        when (intent) {
            is ChatIntent.ChangeDraft -> mutableState.value = state.value.copy(
                draft = intent.value,
                generationError = if (state.value.failedGeneration != null) state.value.generationError else null,
            )
            ChatIntent.Send -> send()
            ChatIntent.RetryGeneration -> state.value.failedGeneration?.let { generate(it) }
            ChatIntent.DismissGenerationFailure -> if (!state.value.generating) {
                mutableState.value = state.value.copy(failedGeneration = null, generationError = null)
            }
            ChatIntent.OpenProfile -> onProfile()
            ChatIntent.OpenSettings -> onSettings()
            ChatIntent.RetryTemplates -> loadTemplates()
            ChatIntent.RetryHistory -> historySession?.start()
            is ChatIntent.SelectCategory -> mutableState.value = state.value.copy(
                selectedCategory = intent.name,
                selectedTemplate = null,
            )
            is ChatIntent.SelectTemplate -> mutableState.value = state.value.copy(
                selectedTemplate = state.value.templateCategories
                    .flatMap { it.templates }
                    .firstOrNull { it.id == intent.id },
            )
            is ChatIntent.ChangeCategoryDraft -> mutableState.value = state.value.copy(categoryDraft = intent.value, templateFormError = null)
            ChatIntent.CreateCategory -> createCategory()
            ChatIntent.ShowTemplateForm -> showTemplateForm()
            ChatIntent.HideTemplateForm -> mutableState.value = state.value.copy(templateFormVisible = false)
            is ChatIntent.ChangeTemplateTitle -> mutableState.value = state.value.copy(templateTitleDraft = intent.value, templateFormError = null)
            is ChatIntent.ChangeTemplateDescription -> mutableState.value = state.value.copy(templateDescriptionDraft = intent.value, templateFormError = null)
            is ChatIntent.ChangeTemplateCategory -> mutableState.value = state.value.copy(
                templateCategoryDraft = intent.value, creatingCategory = false, templateFormError = null,
            )
            is ChatIntent.SetCreatingCategory -> mutableState.value = state.value.copy(creatingCategory = intent.value, templateFormError = null)
            ChatIntent.CreateTemplate -> createTemplate()
            ChatIntent.UseSelectedTemplate -> state.value.selectedTemplate?.let { template ->
                if (template.isLocal) {
                    if (template.description.isBlank() || template.description.length > 12000) {
                        mutableState.value = state.value.copy(
                            generationError = if (state.value.failedGeneration != null) state.value.generationError
                            else "Укажите текст инструкции шаблона длиной до 12 000 символов.",
                        )
                    } else {
                        mutableState.value = state.value.copy(
                            generationContext = GenerationContext(localPrompt = template.description),
                            appliedTemplateTitle = template.title,
                            generationError = if (state.value.failedGeneration != null) state.value.generationError else null,
                            pendingPrompt = null, pendingGenerationContext = null,
                        )
                    }
                } else onUseTemplate(template.id)
            }
            ChatIntent.ClearTemplateInstruction -> mutableState.value = state.value.copy(
                generationContext = null, appliedTemplateTitle = null,
                pendingPrompt = null, pendingGenerationContext = null,
                generationError = if (state.value.failedGeneration != null) state.value.generationError else null,
            )
            ChatIntent.ConfirmDraftReplacement -> {
                val prompt = state.value.pendingPrompt ?: return
                mutableState.value = state.value.copy(
                    draft = prompt, pendingPrompt = null,
                    generationContext = state.value.pendingGenerationContext, pendingGenerationContext = null,
                    appliedTemplateTitle = null,
                )
            }
            ChatIntent.CancelDraftReplacement -> mutableState.value = state.value.copy(pendingPrompt = null, pendingGenerationContext = null)
        }
    }

    private fun showTemplateForm() {
        val current = state.value
        val category = current.templateCategoryDraft.ifBlank {
            current.selectedCategory ?: current.templateCategories.firstOrNull()?.name.orEmpty()
        }
        mutableState.value = current.copy(
            templateFormVisible = true,
            templateCategoryDraft = category,
            creatingCategory = current.creatingCategory || current.templateCategories.isEmpty(),
            templateFormError = null,
        )
    }

    fun applyPrompt(text: String, context: GenerationContext? = null) {
        if (text.isBlank()) return
        mutableState.value = if (state.value.draft.isNotEmpty()) {
            state.value.copy(pendingPrompt = text, pendingGenerationContext = context)
        } else {
            state.value.copy(draft = text, pendingPrompt = null, generationContext = context, pendingGenerationContext = null, appliedTemplateTitle = null)
        }
    }

    private fun send() {
        if (state.value.generating || state.value.failedGeneration != null) return
        val draft = state.value.draft.trim()
        if (draft.isEmpty()) return
        val context = state.value.generationContext
        if (draft.length > 12000) {
            mutableState.value = state.value.copy(generationError = "Сообщение слишком длинное. Максимум — 12 000 символов.")
            return
        }
        if (generation == null) {
            mutableState.value = state.value.copy(generationError = "Генерация сейчас недоступна.")
            return
        }
        mutableState.value = state.value.copy(
            draft = "",
            messages = state.value.messages + ChatMessage.User(draft),
        )
        historySession?.record(ChatMessage.User(draft))
        generate(GenerationRequest(context, draft))
    }

    private fun generate(request: GenerationRequest) {
        if (state.value.generating) return
        val repository = generation ?: return
        mutableState.value = state.value.copy(generating = true, generationError = null, failedGeneration = null)
        scope.launch {
            try {
                val answer = repository.generate(request)
                mutableState.value = state.value.copy(
                    generating = false, model = answer.model,
                    messages = state.value.messages + ChatMessage.Assistant(answer.text, answer.model),
                )
                historySession?.record(ChatMessage.Assistant(answer.text, answer.model))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = when ((error as? GenerationException)?.reason) {
                    GenerationException.Reason.UNAUTHORIZED -> "Сессия истекла. Войдите в аккаунт заново."
                    GenerationException.Reason.FORBIDDEN -> "Доступ запрещён."
                    GenerationException.Reason.INVALID_INPUT -> "Проверьте сообщение и параметры шаблона."
                    GenerationException.Reason.TEMPLATE_NOT_FOUND -> "Шаблон больше недоступен. Выберите другой."
                    GenerationException.Reason.RATE_LIMITED -> "Слишком много запросов. Повторите немного позже."
                    GenerationException.Reason.OFFLINE -> "Нет подключения к интернету."
                    GenerationException.Reason.TIMEOUT -> "Модель не успела ответить. Повторите попытку позже."
                    GenerationException.Reason.MODEL_BUSY -> "Сервис модели временно недоступен или перегружен. Повторите попытку позже."
                    GenerationException.Reason.CONNECTION -> "Не удалось установить соединение. Повторите попытку."
                    GenerationException.Reason.UNAVAILABLE -> "Ошибка сервера. Попробуйте позже."
                    else -> "Не удалось получить ответ. Повторите попытку."
                }
                mutableState.value = state.value.copy(generating = false, generationError = message, failedGeneration = request)
            }
        }
    }

    private fun loadTemplates() {
        val repository = templates ?: return
        templatesJob?.cancel()
        mutableState.value = state.value.copy(templatesLoading = true, templatesError = null)
        templatesJob = scope.launch {
            try {
                repository.categories().collect { snapshot ->
                    val categories = snapshot.categories
                    val selectedCategory = state.value.selectedCategory?.takeIf { selected -> snapshot.isLoading || categories.any { it.name == selected } }
                    val warning = when {
                        snapshot.issues.size > 1 -> "Не удалось полностью загрузить шаблоны с устройства и сервера. Доступные данные показаны."
                        ChatTemplateLoadIssue.SERVER_CATALOG in snapshot.issues -> "Серверный каталог загружен не полностью. Доступные шаблоны показаны."
                        ChatTemplateLoadIssue.LOCAL_STORAGE in snapshot.issues -> "Локальные данные прочитаны не полностью. Доступные шаблоны показаны."
                        else -> null
                    }
                    mutableState.value = state.value.copy(
                        templateCategories = categories,
                        templatesLoading = snapshot.isLoading,
                        templatesError = warning,
                        selectedCategory = selectedCategory,
                        selectedTemplate = state.value.selectedTemplate?.takeIf { selected ->
                            snapshot.isLoading || categories.any { category -> category.templates.any { it.id == selected.id && it.isLocal == selected.isLocal } }
                        },
                    )
                }
            }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { mutableState.value = state.value.copy(templatesLoading = false, templatesError = "Не удалось загрузить шаблоны. Повторите попытку.") }
        }
    }

    private fun createCategory() {
        val repository = templates ?: return
        if (state.value.categorySaving) return
        val name = state.value.categoryDraft.trim()
        if (name.isEmpty()) {
            mutableState.value = state.value.copy(templateFormError = "Введите название категории.")
            return
        }
        mutableState.value = state.value.copy(categorySaving = true, templateFormError = null)
        scope.launch {
            try {
                repository.createCategory(name)
                mutableState.value = state.value.copy(
                    categoryDraft = "",
                    templateCategoryDraft = name,
                    creatingCategory = false,
                    selectedCategory = name,
                    selectedTemplate = null,
                    categorySaving = false,
                    templateFormError = null,
                )
                loadTemplates()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = state.value.copy(categorySaving = false, templateFormError = "Не удалось сохранить категорию.")
            }
        }
    }

    private fun createTemplate() {
        val repository = templates ?: return
        val current = state.value
        val category = (if (current.creatingCategory) current.categoryDraft else current.templateCategoryDraft).trim()
        if (current.templateTitleDraft.isBlank() || category.isBlank()) {
            mutableState.value = current.copy(templateFormError = "Укажите название шаблона и категорию.")
            return
        }
        if (current.templateDescriptionDraft.isBlank() || current.templateDescriptionDraft.length > 12000) {
            mutableState.value = current.copy(templateFormError = "Укажите инструкцию для модели длиной до 12 000 символов.")
            return
        }
        mutableState.value = current.copy(templateSaving = true, templateFormError = null)
        scope.launch {
            try {
                repository.createTemplate(ChatTemplateDraft(
                    title = current.templateTitleDraft,
                    description = current.templateDescriptionDraft,
                    category = category,
                ))
                mutableState.value = state.value.copy(
                    templateTitleDraft = "",
                    templateDescriptionDraft = "",
                    templateCategoryDraft = "",
                    categoryDraft = "",
                    creatingCategory = false,
                    templateFormError = null,
                    templateFormVisible = false,
                    templateSaving = false,
                    selectedCategory = category,
                    selectedTemplate = null,
                )
                loadTemplates()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableState.value = state.value.copy(templateSaving = false, templateFormError = "Не удалось сохранить шаблон.")
            }
        }
    }
}
