package org.example.project.profile.presentation

import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.LifecycleRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.example.project.profile.domain.ProfileException
import org.example.project.profile.domain.ProfileRepository
import org.example.project.profile.domain.UserProfile
import kotlin.test.*

class ProfileComponentTest {
    private val profile = UserProfile("id", "Алёна", "Соловьёва", "alena@example.com")
    private val repository = ProfileRepository { profile }

    @Test fun navigationAndLogoutArePreserved() {
        var backs = 0
        var chats = 0
        var settings = 0
        var logouts = 0
        val component = ProfileComponent(DefaultComponentContext(LifecycleRegistry()), repository,
            dispatcher = Dispatchers.Unconfined,
            onBack = { backs++ }, onChat = { chats++ }, onSettings = { settings++ }, onLogout = { logouts++ })
        component.onIntent(ProfileIntent.Back)
        component.onIntent(ProfileIntent.OpenChat)
        component.onIntent(ProfileIntent.OpenSettings)
        component.onIntent(ProfileIntent.Logout)
        component.onIntent(ProfileIntent.Logout)
        assertEquals(listOf(1, 1, 1, 1), listOf(backs, chats, settings, logouts))
    }

    @Test fun loadingThenApiProfilePreservesCyrillicAndEmail() = runTest {
        val gate = CompletableDeferred<UserProfile>()
        val component = ProfileComponent(DefaultComponentContext(LifecycleRegistry()), ProfileRepository { gate.await() },
            dispatcher = StandardTestDispatcher(testScheduler))
        assertTrue(component.state.value.isLoading)
        assertNull(component.state.value.profile)
        testScheduler.runCurrent()
        gate.complete(profile)
        testScheduler.runCurrent()
        assertFalse(component.state.value.isLoading)
        assertEquals(profile, component.state.value.profile)
        assertEquals("Алёна Соловьёва", component.state.value.displayName)
        assertEquals("А", component.state.value.avatarInitial)
        assertEquals("alena@example.com", component.state.value.email)
        assertNull(component.state.value.error)
    }

    @Test fun failedLoadShowsErrorAndRetryRecoversWithoutDuplicateRequests() = runTest {
        var calls = 0
        val gate = CompletableDeferred<UserProfile>()
        val component = ProfileComponent(DefaultComponentContext(LifecycleRegistry()), ProfileRepository {
            calls++
            if (calls == 1) throw ProfileException(ProfileException.Reason.UNAVAILABLE)
            gate.await()
        }, dispatcher = StandardTestDispatcher(testScheduler))
        testScheduler.runCurrent()
        assertNotNull(component.state.value.error)
        assertNull(component.state.value.profile)
        assertFalse(component.state.value.isLoading)
        component.onIntent(ProfileIntent.Retry)
        component.onIntent(ProfileIntent.Retry)
        testScheduler.runCurrent()
        assertEquals(2, calls)
        assertTrue(component.state.value.isLoading)
        assertNull(component.state.value.error)
        gate.complete(profile)
        testScheduler.runCurrent()
        assertEquals(profile, component.state.value.profile)
    }

    @Test fun expiredSessionShowsExplicitErrorInsteadOfEmptyProfile() = runTest {
        val component = ProfileComponent(DefaultComponentContext(LifecycleRegistry()), ProfileRepository {
            throw ProfileException(ProfileException.Reason.UNAUTHORIZED)
        }, dispatcher = StandardTestDispatcher(testScheduler))
        testScheduler.runCurrent()
        assertTrue(component.state.value.error.orEmpty().contains("Сессия истекла"))
        assertNull(component.state.value.profile)
        assertFalse(component.state.value.isLoading)
    }

    @Test fun destroyingProfileCancelsRequest() = runTest {
        val lifecycle = LifecycleRegistry().also { it.onCreate() }
        val gate = CompletableDeferred<UserProfile>()
        var cancelled = false
        val component = ProfileComponent(DefaultComponentContext(lifecycle), ProfileRepository {
            try { gate.await() } finally { cancelled = true }
        }, dispatcher = StandardTestDispatcher(testScheduler))
        testScheduler.runCurrent()
        lifecycle.onDestroy()
        testScheduler.runCurrent()
        gate.complete(profile)
        testScheduler.runCurrent()
        assertTrue(cancelled)
        assertNull(component.state.value.profile)
    }

    @Test fun logoutCancelsLoadAndPreventsRetry() = runTest {
        val gate = CompletableDeferred<UserProfile>()
        var calls = 0
        val component = ProfileComponent(DefaultComponentContext(LifecycleRegistry()), ProfileRepository {
            calls++
            gate.await()
        }, dispatcher = StandardTestDispatcher(testScheduler))
        testScheduler.runCurrent()
        component.onIntent(ProfileIntent.Logout)
        component.onIntent(ProfileIntent.Retry)
        testScheduler.runCurrent()
        gate.complete(profile)
        testScheduler.runCurrent()
        assertEquals(1, calls)
        assertTrue(component.state.value.isLoggingOut)
        assertNull(component.state.value.profile)
    }
}
