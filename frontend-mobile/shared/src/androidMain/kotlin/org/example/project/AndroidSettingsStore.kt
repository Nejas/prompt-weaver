package org.example.project

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.example.project.settings.data.SettingsStore
import org.example.project.settings.domain.AppSettings
import org.example.project.settings.domain.AppTheme

class AndroidSettingsStore(context: Context) : SettingsStore {
    private val preferences = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
    override suspend fun read(): AppSettings = withContext(Dispatchers.IO) {
        val defaults = AppSettings()
        AppSettings(
            theme = AppTheme.entries.firstOrNull { it.name == preferences.getString("theme", null) } ?: defaults.theme,
            textSize = preferences.getInt("text_size", defaults.textSize).coerceIn(12, 22),
            saveHistory = preferences.getBoolean("save_history", defaults.saveHistory),
        )
    }
    override suspend fun write(settings: AppSettings): Unit = withContext(Dispatchers.IO) {
        check(preferences.edit().putString("theme", settings.theme.name)
            .putInt("text_size", settings.textSize).putBoolean("save_history", settings.saveHistory).commit()) {
            "Settings could not be saved"
        }
    }
}
