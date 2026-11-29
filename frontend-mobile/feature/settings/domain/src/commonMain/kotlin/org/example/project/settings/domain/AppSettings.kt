package org.example.project.settings.domain
data class AppSettings(val theme: AppTheme = AppTheme.Dark, val textSize: Int = 16, val saveHistory: Boolean = true)
