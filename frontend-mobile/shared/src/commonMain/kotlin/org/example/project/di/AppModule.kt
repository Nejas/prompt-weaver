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
import org.example.project.network.GatewayConfig
import org.example.project.network.createHttpClient
import org.koin.core.Koin
import org.koin.core.context.startKoin
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module

fun appModule(gatewayBaseUrl: String, tokenStore: TokenStore, localTemplates: LocalChatTemplateStore, settingsStore: SettingsStore, historyStore: ChatHistoryStore) = module {
    single<SettingsRepository> { PersistentSettingsRepository(settingsStore) }
    single<DispatcherProvider> { DefaultDispatcherProvider() }
    single { GatewayConfig(gatewayBaseUrl) }
    single { createHttpClient(get()) }
    single<CatalogRepository> { HttpCatalogRepository(get(), get<DispatcherProvider>().io) }
    single<ChatTemplateRepository> { MergedChatTemplateRepository(get(), localTemplates, get<DispatcherProvider>().default) }
    single { SessionClient(get(), tokenStore, get<DispatcherProvider>().io) }
    single<AuthRepository> { get<SessionClient>() }
    single<SessionRepository> { get<SessionClient>() }
    single<SessionRecoveryRepository> { DefaultSessionRecoveryRepository(get()) }
    single<GenerationRepository> {
        val sessions = get<SessionRepository>()
        HttpGenerationRepository(get(), get<DispatcherProvider>().io) {
            try { sessions.refresh()?.accessToken }
            catch (_: AuthException.Unauthorized) { throw GenerationException(GenerationException.Reason.UNAUTHORIZED) }
        }
    }
    single<ProfileRepository> {
        val sessions = get<SessionRepository>()
        HttpProfileRepository(get(), get<DispatcherProvider>().io) {
            try { sessions.refresh()?.accessToken }
            catch (_: AuthException.Unauthorized) { throw ProfileException(ProfileException.Reason.UNAUTHORIZED) }
            catch (_: AuthException.Unavailable) { throw ProfileException(ProfileException.Reason.UNAVAILABLE) }
        }
    }
    factory { (context: ComponentContext) ->
        val profiles = get<ProfileRepository>()
        AppRoot(
            context = context, catalogRepository = get(), authRepository = get(),
            sessionRepository = get(), dispatcher = get<DispatcherProvider>().main,
            profileRepository = profiles, sessionRecoveryRepository = get(), chatTemplates = get(), generation = get(),
            settingsRepository = get(), historyFactory = { AccountChatHistoryRepository(historyStore) { profiles.getProfile().id } },
        )
    }
}

fun initializeDependencies(gatewayBaseUrl: String, tokenStore: TokenStore, localTemplates: LocalChatTemplateStore, settingsStore: SettingsStore, historyStore: ChatHistoryStore): Koin =
    startKoin { modules(appModule(gatewayBaseUrl, tokenStore, localTemplates, settingsStore, historyStore)) }.koin

fun createAppComponent(koin: Koin, context: ComponentContext): AppRoot =
    koin.get { parametersOf(context) }
