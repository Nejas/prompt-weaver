package org.example.project

import android.app.Application
import org.example.project.di.initializeDependencies

class PromptApplication : Application() {
    lateinit var dependencies: org.koin.core.Koin
        private set
    override fun onCreate() {
        super.onCreate()
        val networkStatus = AndroidNetworkStatus(this)
        dependencies = initializeDependencies(
            gatewayBaseUrl = BuildConfig.GATEWAY_BASE_URL,
            tokenStore = AndroidTokenStore(this),
            localTemplates = AndroidLocalChatTemplateStore(this),
            settingsStore = AndroidSettingsStore(this),
            historyStore = AndroidChatHistoryStore(this),
            isOffline = networkStatus::isOffline,
            allowCleartext = BuildConfig.DEBUG,
            enableDebugLogging = BuildConfig.DEBUG,
        )
    }
}
