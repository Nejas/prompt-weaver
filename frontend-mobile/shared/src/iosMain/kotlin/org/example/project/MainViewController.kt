package org.example.project

import androidx.compose.ui.window.ComposeUIViewController
import com.arkivanov.decompose.DefaultComponentContext
import com.arkivanov.essenty.lifecycle.ApplicationLifecycle
import org.example.project.di.initializeDependencies
import org.example.project.di.createAppComponent
import platform.Foundation.NSBundle

private val rootComponent by lazy {
    val bundle = NSBundle.mainBundle
    val gatewayUrl = bundle.objectForInfoDictionaryKey("GatewayBaseUrl") as? String
        ?: error("GatewayBaseUrl is not configured")
    val allowCleartext = (bundle.objectForInfoDictionaryKey("AllowCleartextGateway") as? Boolean) == true
    val enableDebugLogging = (bundle.objectForInfoDictionaryKey("EnableNetworkDebugLogging") as? Boolean) == true
    val dependencies = initializeDependencies(
        gatewayBaseUrl = gatewayUrl,
        tokenStore = IosTokenStore(),
        localTemplates = IosLocalChatTemplateStore(),
        settingsStore = IosSettingsStore(),
        historyStore = IosChatHistoryStore(),
        allowCleartext = allowCleartext,
        enableDebugLogging = enableDebugLogging,
    )
    createAppComponent(dependencies, DefaultComponentContext(ApplicationLifecycle()))
}

fun MainViewController(): platform.UIKit.UIViewController {
    val component = rootComponent
    return ComposeUIViewController { App(component) }
}
