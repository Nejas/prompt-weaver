package org.example.project.di

import com.arkivanov.decompose.ComponentContext
import org.example.project.AppRoot
import org.example.project.auth.data.SessionClient
import org.example.project.auth.domain.AuthRepository
import org.example.project.auth.domain.SessionRepository
import org.example.project.auth.domain.TokenStore
import org.example.project.catalog.data.HttpCatalogRepository
import org.example.project.catalog.domain.CatalogRepository
import org.example.project.chat.data.LocalChatTemplateStore
import org.example.project.chat.data.MergedChatTemplateRepository
import org.example.project.chat.domain.ChatTemplateRepository
import org.example.project.chat.domain.GenerationRepository
import org.example.project.chat.domain.GenerationException
import org.example.project.chat.data.HttpGenerationRepository
import org.example.project.auth.domain.AuthException
import org.example.project.auth.domain.SessionRecoveryRepository
import org.example.project.auth.data.DefaultSessionRecoveryRepository
import org.example.project.profile.domain.ProfileRepository
import org.example.project.profile.domain.ProfileException
import org.example.project.profile.data.HttpProfileRepository
import org.example.project.settings.data.SettingsStore
import org.example.project.settings.data.PersistentSettingsRepository
import org.example.project.settings.domain.SettingsRepository
import org.example.project.chat.data.ChatHistoryStore
import org.example.project.chat.data.AccountChatHistoryRepository
import org.example.project.network.NetworkErrorClassifier
import org.example.project.network.GatewayConfig
import org.example.project.network.createHttpClient
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module

fun appModule(
    gatewayBaseUrl: String,
    tokenStore: TokenStore,
    localTemplates: LocalChatTemplateStore,
    settingsStore: SettingsStore,
    historyStore: ChatHistoryStore,
    isOffline: () -> Boolean = { false },
    allowCleartext: Boolean = false,
    enableDebugLogging: Boolean = false,
) = module {
    single<SettingsRepository> { PersistentSettingsRepository(settingsStore) }
    single<DispatcherProvider> { DefaultDispatcherProvider() }
    single { NetworkErrorClassifier(isOffline) }
    single { GatewayConfig(gatewayBaseUrl, allowCleartext = allowCleartext, enableDebugLogging = enableDebugLogging) }
    single { createHttpClient(get()) }
    single<CatalogRepository> { HttpCatalogRepository(get(), get<DispatcherProvider>().io, get()) }
    single<ChatTemplateRepository> { MergedChatTemplateRepository(get(), localTemplates, get<DispatcherProvider>().default) }
    single { SessionClient(get(), tokenStore, get<DispatcherProvider>().io, get()) }
    single<AuthRepository> { get<SessionClient>() }
    single<SessionRepository> { get<SessionClient>() }
    single<SessionRecoveryRepository> { DefaultSessionRecoveryRepository(get()) }
    single<GenerationRepository> {
        val sessions = get<SessionRepository>()
        suspend fun resolveToken(block: suspend () -> String?): String? = try {
            block()
        } catch (error: AuthException) {
            throw GenerationException(when (error) {
                is AuthException.Unauthorized -> GenerationException.Reason.UNAUTHORIZED
                is AuthException.Unavailable -> when (error.reason) {
                    org.example.project.auth.domain.AuthUnavailableReason.OFFLINE -> GenerationException.Reason.OFFLINE
                    org.example.project.auth.domain.AuthUnavailableReason.TIMEOUT -> GenerationException.Reason.TIMEOUT
                    org.example.project.auth.domain.AuthUnavailableReason.CONNECTION -> GenerationException.Reason.CONNECTION
                    org.example.project.auth.domain.AuthUnavailableReason.SERVER -> GenerationException.Reason.UNAVAILABLE
                }
                else -> GenerationException.Reason.UNEXPECTED
            })
        }
        HttpGenerationRepository(
            client = get(),
            ioDispatcher = get<DispatcherProvider>().io,
            errors = get(),
            refreshAccessToken = { failedToken -> resolveToken { sessions.refreshAfterUnauthorized(failedToken) } },
            onSessionInvalidated = { sessions.invalidateSession() },
            accessToken = { resolveToken { sessions.accessToken() } },
        )
    }
    single<ProfileRepository> {
        val sessions = get<SessionRepository>()
        suspend fun resolveToken(block: suspend () -> String?): String? = try {
            block()
        } catch (error: AuthException) {
            throw ProfileException(when (error) {
                is AuthException.Unauthorized -> ProfileException.Reason.UNAUTHORIZED
                is AuthException.Unavailable -> when (error.reason) {
                    org.example.project.auth.domain.AuthUnavailableReason.OFFLINE -> ProfileException.Reason.OFFLINE
                    org.example.project.auth.domain.AuthUnavailableReason.TIMEOUT -> ProfileException.Reason.TIMEOUT
                    org.example.project.auth.domain.AuthUnavailableReason.CONNECTION -> ProfileException.Reason.CONNECTION
                    org.example.project.auth.domain.AuthUnavailableReason.SERVER -> ProfileException.Reason.UNAVAILABLE
                }
                else -> ProfileException.Reason.UNEXPECTED
            })
        }
        HttpProfileRepository(
            client = get(),
            ioDispatcher = get<DispatcherProvider>().io,
            errors = get(),
            refreshAccessToken = { failedToken -> resolveToken { sessions.refreshAfterUnauthorized(failedToken) } },
            onSessionInvalidated = { sessions.invalidateSession() },
            accessToken = { resolveToken { sessions.accessToken() } },
        )
    }
    factory { (context: ComponentContext) ->
        val profiles = get<ProfileRepository>()
        AppRoot(
            context = context, catalogRepository = get(), authRepository = get(),
            sessionRepository = get(), dispatcher = get<DispatcherProvider>().main,
            profileRepository = profiles, sessionRecoveryRepository = get(), chatTemplates = get(), generation = get(),
            settingsRepository = get(), historyFactory = { AccountChatHistoryRepository(historyStore) { profiles.getProfile().id } },
            sessionExpired = get<SessionClient>().sessionExpired,
        )
    }
}

fun initializeDependencies(
    gatewayBaseUrl: String,
    tokenStore: TokenStore,
    localTemplates: LocalChatTemplateStore,
    settingsStore: SettingsStore,
    historyStore: ChatHistoryStore,
    isOffline: () -> Boolean = { false },
    allowCleartext: Boolean = false,
    enableDebugLogging: Boolean = false,
): Koin =
    startKoin {
        modules(
            appModule(
                gatewayBaseUrl = gatewayBaseUrl,
                tokenStore = tokenStore,
                localTemplates = localTemplates,
                settingsStore = settingsStore,
                historyStore = historyStore,
                isOffline = isOffline,
                allowCleartext = allowCleartext,
                enableDebugLogging = enableDebugLogging,
            ),
        )
    }.koin

fun createAppComponent(koin: Koin, context: ComponentContext): AppRoot =
    koin.get { parametersOf(context) }
