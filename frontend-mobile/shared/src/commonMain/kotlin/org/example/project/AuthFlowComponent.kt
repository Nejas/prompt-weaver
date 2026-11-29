package org.example.project

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.essenty.lifecycle.doOnDestroy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.example.project.auth.domain.AuthRepository
import org.example.project.auth.domain.SessionRepository
import org.example.project.auth.presentation.LoginComponent
import org.example.project.auth.presentation.RegistrationComponent

sealed interface AuthFlowState {
    data class Login(val component: LoginComponent) : AuthFlowState
    data class Registration(val component: RegistrationComponent) : AuthFlowState
}

class AuthFlowComponent(
    private val context: ComponentContext,
    private val authRepository: AuthRepository,
    private val sessionRepository: SessionRepository,
    private val dispatcher: CoroutineDispatcher,
    private val onAuthenticated: () -> Unit,
) : ComponentContext by context {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var registrationCheck: Job? = null
    private enum class Screen { Login, Registration }
    private val navigation = StackNavigation<Screen>()
    private val children = childStack(
        source = navigation, serializer = null, initialConfiguration = Screen.Login,
    ) { screen, child ->
        when (screen) {
            Screen.Login -> createLogin(child)
            Screen.Registration -> createRegistration(child)
        }
    }
    private val mutableState = MutableStateFlow<AuthFlowState>(children.value.active.instance)
    val state = mutableState.asStateFlow()

    init {
        children.subscribe { mutableState.value = it.active.instance }
        lifecycle.doOnDestroy { scope.cancel() }
    }

    private fun finishRegistration() {
        registrationCheck = scope.launch {
            try {
                val tokens = sessionRepository.refresh()
                ensureActive()
                if (tokens != null) onAuthenticated()
                else showLogin()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                showLogin()
            }
        }
    }

    private fun showLogin() {
        cancelActiveRequest()
        navigation.replaceAll(Screen.Login)
    }

    private fun showRegistration() {
        cancelActiveRequest()
        navigation.replaceAll(Screen.Registration)
    }

    private fun cancelActiveRequest() {
        registrationCheck?.cancel()
    }

    private fun createLogin(child: ComponentContext): AuthFlowState.Login = AuthFlowState.Login(
        LoginComponent(
            context = child,
            sessions = sessionRepository,
            dispatcher = dispatcher,
            onLoggedIn = onAuthenticated,
            back = {},
            onRegister = ::showRegistration,
        ),
    )

    private fun createRegistration(child: ComponentContext): AuthFlowState.Registration = AuthFlowState.Registration(
        RegistrationComponent(
            componentContext = child,
            repository = authRepository,
            mainDispatcher = dispatcher,
            onRegistered = ::finishRegistration,
            onBack = ::showLogin,
            onLogin = ::showLogin,
        ),
    )
}
