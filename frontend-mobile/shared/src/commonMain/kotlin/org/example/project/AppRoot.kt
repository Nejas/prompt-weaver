package org.example.project

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.pop
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.essenty.lifecycle.doOnDestroy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.Serializable
import org.example.project.auth.domain.AuthRepository
import org.example.project.auth.domain.SessionRepository
import org.example.project.auth.domain.SessionRecoveryRepository
import org.example.project.auth.domain.SessionRecoveryResult
import org.example.project.auth.domain.SessionRecoveryError
import org.example.project.auth.presentation.AuthUiMessage
import org.example.project.auth.presentation.SessionComponent
import org.example.project.catalog.domain.CatalogRepository
import org.example.project.catalog.presentation.DetailsComponent
import org.example.project.chat.presentation.ChatComponent
import org.example.project.profile.presentation.ProfileComponent
import org.example.project.profile.domain.ProfileRepository
import org.example.project.settings.presentation.SettingsComponent
import org.example.project.settings.domain.AppSettings
import org.example.project.settings.domain.SettingsRepository
import org.example.project.chat.domain.ChatHistoryRepository
import org.example.project.chat.domain.ChatTemplateRepository
import org.example.project.chat.domain.GenerationRepository
import org.example.project.chat.domain.GenerationContext
import org.example.project.catalog.domain.AppliedTemplatePrompt

class AppRoot(
    context: ComponentContext,
    catalogRepository: CatalogRepository,
    authRepository: AuthRepository,
    private val sessionRepository: SessionRepository,
    dispatcher: CoroutineDispatcher,
    private val profileRepository: ProfileRepository,
    private val sessionRecoveryRepository: SessionRecoveryRepository,
    private val chatTemplates: ChatTemplateRepository? = null,
    private val generation: GenerationRepository? = null,
    private val settingsRepository: SettingsRepository,
    private val historyFactory: () -> ChatHistoryRepository? = { null },
    private val sessionExpired: Flow<Unit> = emptyFlow(),
) : ComponentContext by context {
    private val navigation = StackNavigation<Config>()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var recoveryJob: Job? = null
    private var pendingAuthNotice: AuthUiMessage? = null
    private val mutableStartupState = kotlinx.coroutines.flow.MutableStateFlow(StartupState())
    val startupState = mutableStartupState.asStateFlow()
    val settings = settingsRepository.state
    val stack = childStack(
        source = navigation,
        serializer = Config.serializer(),
        // Legacy stacks may contain the removed Catalog route. Recheck the session on upgrade.
        key = "AuthenticatedRootStackV2",
        initialConfiguration = Config.Loading,
        handleBackButton = true,
    ) { config, child ->
        when (config) {
            Config.Loading -> Child.Loading
            Config.Auth -> Child.Auth(
                AuthFlowComponent(
                    context = child,
                    authRepository = authRepository,
                    sessionRepository = sessionRepository,
                    dispatcher = dispatcher,
                    onAuthenticated = { navigation.replaceAll(Config.Chat) },
                    initialNotice = pendingAuthNotice.also { pendingAuthNotice = null },
                ),
            )
            Config.Chat -> Child.Chat(
                ChatComponent(
                    context = child,
                    onProfile = { navigation.pushNew(Config.Profile) },
                    onSettings = { navigation.pushNew(Config.Settings) },
                    templates = chatTemplates,
                    dispatcher = dispatcher,
                    onUseTemplate = { navigation.pushNew(Config.TemplateDetails(it)) },
                    generation = generation,
                    history = historyFactory(),
                    shouldSaveHistory = { settings.value.loaded && settings.value.settings.saveHistory },
                ),
            )
            is Config.TemplateDetails -> Child.TemplateDetails(
                DetailsComponent(
                    context = child,
                    versionId = config.versionId,
                    repository = catalogRepository,
                    dispatcher = dispatcher,
                    onApplyTemplate = { applyPromptToChat(it) },
                    back = { navigation.pop() },
                ),
            )
            Config.Settings -> Child.Settings(SettingsComponent(child, settings, onChange = ::changeSettings, onReload = ::reloadSettings, onBack = { navigation.pop() }))
            Config.Profile -> Child.Profile(
                ProfileComponent(
                    context = child,
                    repository = profileRepository,
                    dispatcher = dispatcher,
                    onBack = { navigation.pop() },
                    onChat = { navigation.pop() },
                    onLogout = {
                        scope.launch {
                            val revoked = try {
                                sessionRepository.logout()
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                reportLogoutFailure()
                                return@launch
                            }
                            pendingAuthNotice = if (revoked) null else AuthUiMessage.LogoutNotConfirmed
                            navigation.replaceAll(Config.Auth)
                        }
                    },
                    onSettings = { navigation.pushNew(Config.Settings) },
                ),
            )
            Config.Session -> Child.Session(
                SessionComponent(
                    context = child,
                    sessions = sessionRepository,
                    dispatcher = dispatcher,
                    onLoggedOut = { navigation.replaceAll(Config.Auth) },
                    openChat = ::reopenChat,
                ),
            )
        }
    }

    private fun changeSettings(change: (AppSettings) -> AppSettings) { scope.launch { settingsRepository.update(change) } }
    private fun reloadSettings() { scope.launch { settingsRepository.load() } }

    private fun reportLogoutFailure() {
        stack.value.items.map { it.instance }.filterIsInstance<Child.Profile>()
            .lastOrNull()?.component?.onLogoutFailed()
    }

    private fun applyPromptToChat(prompt: AppliedTemplatePrompt) {
        if (stack.value.active.instance !is Child.TemplateDetails) return
        val chat = stack.value.items.map { it.instance }.filterIsInstance<Child.Chat>().lastOrNull()
            ?: return
        navigation.pop { popped ->
            if (popped) chat.component.applyPrompt(
                prompt.text, GenerationContext(prompt.templateVersionId, prompt.parameters),
            )
        }
    }

    init {
        lifecycle.doOnDestroy { scope.cancel() }
        navigation.replaceAll(Config.Loading)
        scope.launch {
            sessionExpired.collect {
                val active = stack.value.active.instance
                if (active !is Child.Loading && active !is Child.Auth) {
                    navigation.replaceAll(Config.Auth)
                }
            }
        }
        restoreSession()
    }

    private fun reopenChat() {
        navigation.replaceAll(Config.Loading)
        restoreSession()
    }

    fun onStartupIntent(intent: StartupIntent) {
        when (intent) {
            StartupIntent.Retry -> if (stack.value.active.instance == Child.Loading) restoreSession()
            StartupIntent.ResetSession -> if (stack.value.active.instance == Child.Loading) resetSessionAndSignIn()
        }
    }

    private fun resetSessionAndSignIn() {
        recoveryJob?.cancel()
        recoveryJob = scope.launch {
            mutableStartupState.value = StartupState(isLoading = true)
            try {
                sessionRepository.invalidateSession()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Proceed to sign-in even if local cleanup reported an error.
            }
            ensureActive()
            mutableStartupState.value = StartupState()
            navigation.replaceAll(Config.Auth)
        }
    }

    private fun restoreSession() {
        if (recoveryJob?.isActive == true) return
        mutableStartupState.value = mutableStartupState.value.copy(isLoading = true)
        recoveryJob = scope.launch {
            try {
                if (!settings.value.loaded) settingsRepository.load()
                val result = sessionRecoveryRepository.restore()
                ensureActive()
                mutableStartupState.value = StartupState()
                when (result) {
                    SessionRecoveryResult.Ready -> navigation.replaceAll(Config.Chat)
                    SessionRecoveryResult.SignInRequired -> navigation.replaceAll(Config.Auth)
                    is SessionRecoveryResult.Failed -> mutableStartupState.value = StartupState(error = result.error)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutableStartupState.value = StartupState(error = SessionRecoveryError.UNEXPECTED)
            }
        }
    }

    @Serializable
    sealed interface Config {
        @Serializable data object Loading : Config
        @Serializable data object Auth : Config
        @Serializable data object Chat : Config
        @Serializable data class TemplateDetails(val versionId: String) : Config
        @Serializable data object Profile : Config
        @Serializable data object Session : Config
        @Serializable data object Settings : Config
    }

    sealed interface Child {
        data object Loading : Child
        data class Auth(val component: AuthFlowComponent) : Child
        data class Chat(val component: ChatComponent) : Child
        data class TemplateDetails(val component: DetailsComponent) : Child
        data class Profile(val component: ProfileComponent) : Child
        data class Session(val component: SessionComponent) : Child
        data class Settings(val component: SettingsComponent) : Child
    }
}
