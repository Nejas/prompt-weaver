package org.example.project

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import com.arkivanov.essenty.statekeeper.StateKeeperDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.builtins.serializer
import org.example.project.auth.domain.AuthRepository
import org.example.project.auth.domain.RegisteredUser
import org.example.project.auth.domain.Registration
import org.example.project.auth.domain.SessionRepository
import org.example.project.auth.domain.SessionRecoveryRepository
import org.example.project.auth.domain.SessionRecoveryResult
import org.example.project.auth.domain.SessionRecoveryError
import org.example.project.auth.domain.SessionTokens
import org.example.project.catalog.domain.CatalogRepository
import org.example.project.catalog.domain.ComposedPrompt
import org.example.project.catalog.domain.TemplateDetails
import org.example.project.catalog.domain.TemplatePage
import org.example.project.auth.presentation.LoginIntent
import org.example.project.auth.presentation.RegistrationIntent
import org.example.project.chat.presentation.ChatIntent
import org.example.project.profile.presentation.ProfileIntent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame

class SharedCommonTest {
    @Test
    fun startupErrorCanRetryWithoutParallelRequestsOrOpeningAuth() {
        var attempts = 0
        val gate = CompletableDeferred<SessionRecoveryResult>()
        val root = createRoot(recovery = SessionRecoveryRepository {
            attempts++
            if (attempts == 1) SessionRecoveryResult.Failed(SessionRecoveryError.SERVICE_UNAVAILABLE)
            else gate.await()
        })
        assertIs<AppRoot.Child.Loading>(root.stack.value.active.instance)
        assertEquals(SessionRecoveryError.SERVICE_UNAVAILABLE, root.startupState.value.error)
        assertEquals(false, root.startupState.value.isLoading)
        root.onStartupIntent(StartupIntent.Retry)
        root.onStartupIntent(StartupIntent.Retry)
        assertEquals(2, attempts)
        assertEquals(true, root.startupState.value.isLoading)
        assertEquals(SessionRecoveryError.SERVICE_UNAVAILABLE, root.startupState.value.error)
        gate.complete(SessionRecoveryResult.Ready)
        assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance)
        assertEquals(1, root.stack.value.items.size)
    }

    @Test
    fun rejectedSessionOpensAuthInsteadOfRetryScreen() {
        val root = createRoot(recovery = SessionRecoveryRepository { SessionRecoveryResult.SignInRequired })
        assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
    }

    @Test
    fun destroyingRootCancelsStartupRequest() {
        val lifecycle = LifecycleRegistry().also { it.onCreate() }
        val gate = CompletableDeferred<SessionRecoveryResult>()
        var finished = false
        val root = createRoot(context = DefaultComponentContext(lifecycle), recovery = SessionRecoveryRepository {
            try { gate.await() } finally { finished = true }
        })
        lifecycle.onDestroy()
        gate.complete(SessionRecoveryResult.Ready)
        kotlin.test.assertTrue(finished)
        assertIs<AppRoot.Child.Loading>(root.stack.value.active.instance)
    }

    @Test
    fun successfulLocalCleanupAllowsLogoutWhenRemoteRevocationFails() {
        val sessions = FakeSessionRepository(revoked = false)
        val root = createRoot(sessions)
        assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance).component.onIntent(ChatIntent.OpenProfile)
        assertIs<AppRoot.Child.Profile>(root.stack.value.active.instance).component.onIntent(ProfileIntent.Logout)
        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
        val login = assertIs<AuthFlowState.Login>(auth.component.state.value).component
        assertEquals(org.example.project.auth.presentation.AuthUiMessage.LogoutNotConfirmed, login.state.value.notice)
        assertEquals(null, sessions.tokens)
    }

    @Test
    fun startupResetSessionClearsBrokenSessionAndOpensAuth() {
        val sessions = FakeSessionRepository(failRefresh = true)
        val root = createRoot(sessions)
        assertIs<AppRoot.Child.Loading>(root.stack.value.active.instance)
        assertEquals(SessionRecoveryError.UNEXPECTED, root.startupState.value.error)

        root.onStartupIntent(StartupIntent.ResetSession)

        assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
        assertEquals(null, sessions.tokens)
        assertEquals(1, sessions.invalidations)
    }

    @Test
    fun replacedAuthScreenIsDestroyed() {
        val root = createRoot(FakeSessionRepository(tokens = null))
        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance).component
        val oldLogin = assertIs<AuthFlowState.Login>(auth.state.value).component
        oldLogin.onIntent(LoginIntent.Register)
        assertEquals(com.arkivanov.essenty.lifecycle.Lifecycle.State.DESTROYED, oldLogin.lifecycle.state)
        val registration = assertIs<AuthFlowState.Registration>(auth.state.value).component
        registration.onIntent(RegistrationIntent.Login)
        assertEquals(com.arkivanov.essenty.lifecycle.Lifecycle.State.DESTROYED, registration.lifecycle.state)
    }

    @Test
    fun failedLogoutKeepsProfileAndAllowsRetry() {
        val sessions = FakeSessionRepository(failLogout = true)
        val root = createRoot(sessions)
        assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance).component.onIntent(ChatIntent.OpenProfile)
        val profile = assertIs<AppRoot.Child.Profile>(root.stack.value.active.instance).component
        profile.onIntent(ProfileIntent.Logout)
        assertSame(profile, assertIs<AppRoot.Child.Profile>(root.stack.value.active.instance).component)
        assertEquals(false, profile.state.value.isLoggingOut)
        kotlin.test.assertNotNull(profile.state.value.logoutError)
        sessions.failLogout = false
        profile.onIntent(ProfileIntent.Logout)
        assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
    }

    @Test
    fun profileScreenLoadsFromInjectedRepository() {
        val root = createRoot()
        val chat = assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance).component
        chat.onIntent(ChatIntent.OpenProfile)
        val profile = assertIs<AppRoot.Child.Profile>(root.stack.value.active.instance).component
        assertEquals("Иван Петров", profile.state.value.displayName)
        assertEquals("user@example.com", profile.state.value.email)
        assertEquals(false, profile.state.value.isLoading)
        assertEquals(null, profile.state.value.error)
    }

    @Test
    fun legacyCatalogStackIsIgnoredAndSessionIsCheckedAgain() {
        for (hasSession in listOf(true, false)) {
            val legacyKeeper = StateKeeperDispatcher()
            val legacyContext = DefaultComponentContext(LifecycleRegistry(), stateKeeper = legacyKeeper)
            legacyContext.childStack(
                source = StackNavigation<String>(),
                serializer = String.serializer(),
                initialConfiguration = "Catalog",
                key = "DefaultChildStack",
            ) { _, _ -> Unit }
            val restoredContext = DefaultComponentContext(
                LifecycleRegistry(), stateKeeper = StateKeeperDispatcher(legacyKeeper.save()),
            )

            val root = createRoot(
                sessions = FakeSessionRepository(tokens = if (hasSession) SessionTokens("a", "r", 900) else null),
                context = restoredContext,
            )

            if (hasSession) assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance)
            else assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
            assertEquals(1, root.stack.value.items.size)
        }
    }

    @Test
    fun restoredSessionOpensChatAsTheOnlyScreen() {
        val root = createRoot()

        assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance)
        assertEquals(1, root.stack.value.items.size)
    }

    @Test
    fun absentSessionOpensLogin() {
        val root = createRoot(FakeSessionRepository(tokens = null))

        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
        assertIs<AuthFlowState.Login>(auth.component.state.value)
        assertEquals(1, root.stack.value.items.size)
    }

    @Test
    fun failedSessionRestoreShowsRetryableError() {
        val root = createRoot(FakeSessionRepository(failRefresh = true))

        assertIs<AppRoot.Child.Loading>(root.stack.value.active.instance)
        assertEquals(org.example.project.auth.domain.SessionRecoveryError.UNEXPECTED, root.startupState.value.error)
    }

    @Test
    fun loadingScreenRemainsUntilSessionCheckFinishes() {
        val gate = CompletableDeferred<Unit>()
        val root = createRoot(FakeSessionRepository(refreshGate = gate))

        assertIs<AppRoot.Child.Loading>(root.stack.value.active.instance)
        gate.complete(Unit)

        assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance)
    }

    @Test
    fun successfulLoginReplacesAuthWithChat() {
        val root = createRoot(FakeSessionRepository(tokens = null))
        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
        val login = assertIs<AuthFlowState.Login>(auth.component.state.value).component

        login.onIntent(LoginIntent.UpdateEmail("user@example.com"))
        login.onIntent(LoginIntent.UpdatePassword("password"))
        login.onIntent(LoginIntent.Submit)

        assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance)
        assertEquals(1, root.stack.value.items.size)
    }

    @Test
    fun registrationWithoutSessionReturnsToLogin() {
        val root = createRoot(FakeSessionRepository(tokens = null))

        register(root)

        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
        assertIs<AuthFlowState.Login>(auth.component.state.value)
    }

    @Test
    fun registrationWithSavedSessionOpensChat() {
        val root = createRoot(FakeSessionRepository(tokens = null), registrationCreatesSession = true)

        register(root)

        assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance)
        assertEquals(1, root.stack.value.items.size)
    }

    @Test
    fun returningFromProfileRestoresTheExistingChat() {
        val root = createRoot()
        val chat = assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance)
        chat.component.onIntent(ChatIntent.ChangeDraft("Keep this draft"))
        chat.component.onIntent(ChatIntent.OpenProfile)

        val profile = assertIs<AppRoot.Child.Profile>(root.stack.value.active.instance)
        profile.component.onIntent(ProfileIntent.OpenChat)

        assertSame(chat, root.stack.value.active.instance)
        assertEquals("Keep this draft", chat.component.state.value.draft)
        assertEquals(1, root.stack.value.items.size)
    }

    @Test
    fun logoutClearsChatAndProfileFromBackStack() {
        val sessions = FakeSessionRepository()
        val root = createRoot(sessions)
        val chat = assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance).component
        chat.onIntent(ChatIntent.OpenProfile)
        val profile = assertIs<AppRoot.Child.Profile>(root.stack.value.active.instance).component

        profile.onIntent(ProfileIntent.Logout)

        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
        assertIs<AuthFlowState.Login>(auth.component.state.value)
        assertEquals(1, root.stack.value.items.size)
        assertEquals(null, sessions.tokens)
    }

    @Test
    fun sessionExpirationRedirectsAuthenticatedUserToAuth() {
        val expired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val root = createRoot(sessionExpired = expired)
        val chat = assertIs<AppRoot.Child.Chat>(root.stack.value.active.instance).component
        chat.onIntent(ChatIntent.OpenProfile)
        assertIs<AppRoot.Child.Profile>(root.stack.value.active.instance)

        expired.tryEmit(Unit)

        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance)
        assertIs<AuthFlowState.Login>(auth.component.state.value)
        assertEquals(1, root.stack.value.items.size)
    }

    private fun register(root: AppRoot) {
        val auth = assertIs<AppRoot.Child.Auth>(root.stack.value.active.instance).component
        assertIs<AuthFlowState.Login>(auth.state.value).component.onIntent(LoginIntent.Register)
        val registration = assertIs<AuthFlowState.Registration>(auth.state.value).component
        registration.onIntent(RegistrationIntent.UpdateFirstName("Test"))
        registration.onIntent(RegistrationIntent.UpdateLastName("User"))
        registration.onIntent(RegistrationIntent.UpdateEmail("user@example.com"))
        registration.onIntent(RegistrationIntent.UpdatePassword("password"))
        registration.onIntent(RegistrationIntent.Submit)
    }

    private fun createRoot(
        sessions: FakeSessionRepository = FakeSessionRepository(),
        registrationCreatesSession: Boolean = false,
        context: ComponentContext = DefaultComponentContext(LifecycleRegistry()),
        recovery: SessionRecoveryRepository = org.example.project.auth.data.DefaultSessionRecoveryRepository(sessions),
        sessionExpired: Flow<Unit> = emptyFlow(),
    ) = AppRoot(
        settingsRepository = testSettingsRepository(),
        sessionRecoveryRepository = recovery,
        profileRepository = org.example.project.profile.domain.ProfileRepository {
            org.example.project.profile.domain.UserProfile("user", "Иван", "Петров", "user@example.com")
        },
        context = context,
        catalogRepository = FakeCatalogRepository(),
        authRepository = FakeAuthRepository {
            if (registrationCreatesSession) sessions.tokens = SessionTokens("access", "refresh", 900)
        },
        sessionRepository = sessions,
        dispatcher = Dispatchers.Unconfined,
        sessionExpired = sessionExpired,
    )
}

private class FakeCatalogRepository : CatalogRepository {
    override suspend fun listTemplates(limit: Int, offset: Int) = TemplatePage(emptyList(), limit, offset)
    override suspend fun getTemplate(versionId: String) = TemplateDetails(
        summary = error("Not used"),
        body = "",
        parameters = emptyList(),
    )
    override suspend fun composePrompt(versionId: String, parameters: Map<String, String>) =
        ComposedPrompt(versionId, "")
}

private class FakeAuthRepository(private val onRegister: () -> Unit) : AuthRepository {
    override suspend fun register(registration: Registration): RegisteredUser {
        onRegister()
        return RegisteredUser("user", registration.firstName, registration.lastName, registration.email)
    }
}

private class FakeSessionRepository(
    private val revoked: Boolean = true,
    var failLogout: Boolean = false,
    var tokens: SessionTokens? = SessionTokens("access", "refresh", 900),
    private val failRefresh: Boolean = false,
    private val refreshGate: CompletableDeferred<Unit>? = null,
) : SessionRepository {
    var invalidations: Int = 0
        private set

    override suspend fun login(email: String, password: String): SessionTokens =
        SessionTokens("access", "refresh", 900).also { tokens = it }

    override suspend fun refresh(): SessionTokens? {
        refreshGate?.await()
        check(!failRefresh)
        return tokens
    }

    override suspend fun invalidateSession() {
        invalidations++
        tokens = null
    }

    override suspend fun logout(): Boolean {
        check(!failLogout)
        tokens = null
        return revoked
    }
}
