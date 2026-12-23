package org.example.project.profile.presentation

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.essenty.lifecycle.doOnDestroy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.example.project.profile.domain.ProfileException
import org.example.project.profile.domain.ProfileRepository

class ProfileComponent(
    context: ComponentContext,
    private val repository: ProfileRepository,
    dispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val onBack: () -> Unit = {},
    private val onChat: () -> Unit = {},
    private val onLogout: () -> Unit = {},
    private val onSettings: () -> Unit = {},
) : ComponentContext by context {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutableState = MutableStateFlow(ProfileState())
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null

    init {
        lifecycle.doOnDestroy { scope.cancel() }
        loadProfile()
    }

    private fun loadProfile() {
        if (state.value.isLoggingOut || loadJob?.isActive == true) return
        mutableState.value = state.value.copy(isLoading = true, error = null)
        loadJob = scope.launch {
            try {
                val profile = repository.getProfile()
                ensureActive()
                mutableState.value = state.value.copy(profile = profile, isLoading = false)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = when ((error as? ProfileException)?.reason) {
                    ProfileException.Reason.UNAUTHORIZED -> "Сессия истекла. Выйдите из аккаунта и войдите снова."
                    ProfileException.Reason.FORBIDDEN -> "Доступ запрещён."
                    ProfileException.Reason.UNAVAILABLE -> "Ошибка сервера. Попробуйте позже."
                    ProfileException.Reason.OFFLINE -> "Нет подключения к интернету."
                    ProfileException.Reason.TIMEOUT -> "Сервер не отвечает. Попробуйте позже."
                    ProfileException.Reason.CONNECTION -> "Не удалось установить соединение. Повторите попытку."
                    else -> "Не удалось загрузить данные профиля. Повторите попытку."
                }
                mutableState.value = state.value.copy(isLoading = false, error = message)
            }
        }
    }

    fun onIntent(intent: ProfileIntent) {
        when (intent) {
            ProfileIntent.Back -> onBack()
            ProfileIntent.OpenChat -> onChat()
            ProfileIntent.Retry -> loadProfile()
            ProfileIntent.Logout -> performLogout()
            ProfileIntent.OpenSettings -> onSettings()
        }
    }

    private fun performLogout() {
        if (state.value.isLoggingOut) return
        mutableState.value = state.value.copy(isLoggingOut = true, logoutError = null)
        loadJob?.cancel()
        onLogout()
    }

    fun onLogoutFailed() {
        mutableState.value = state.value.copy(
            isLoggingOut = false, isLoading = false,
            logoutError = "Не удалось удалить сессию с устройства. Повторите выход из аккаунта.",
        )
    }
}
