package org.example.project

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.example.project.settings.data.SettingsStore
import org.example.project.settings.domain.AppSettings
import org.example.project.settings.domain.AppTheme
import platform.Foundation.NSUserDefaults

class IosSettingsStore : SettingsStore {
    private val defaults = NSUserDefaults.standardUserDefaults
    override suspend fun read(): AppSettings = withContext(Dispatchers.IO) {
        val initial = AppSettings()
        AppSettings(
            theme = AppTheme.entries.firstOrNull { it.name == defaults.stringForKey("app_settings.theme") } ?: initial.theme,
            textSize = if (defaults.objectForKey("app_settings.text_size") == null) initial.textSize
                else defaults.integerForKey("app_settings.text_size").toInt().coerceIn(12, 22),
            saveHistory = if (defaults.objectForKey("app_settings.save_history") == null) initial.saveHistory
                else defaults.boolForKey("app_settings.save_history"),
        )
    }
    override suspend fun write(settings: AppSettings): Unit = withContext(Dispatchers.IO) {
        defaults.setObject(settings.theme.name, forKey = "app_settings.theme")
        defaults.setInteger(settings.textSize.toLong(), forKey = "app_settings.text_size")
        defaults.setBool(settings.saveHistory, forKey = "app_settings.save_history")
    }
}
