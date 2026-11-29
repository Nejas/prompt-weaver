package org.example.project

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import org.example.project.settings.domain.AppTheme
import org.example.project.ui.theme.CompliTheme

@Composable
fun App(component: AppRoot) {
    val snapshot by component.settings.collectAsState()
    val saved = snapshot.settings
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * (saved.textSize.toFloat() / 16f))
    ) {
        CompliTheme(
            darkTheme = when (saved.theme) {
                AppTheme.Light -> false
                AppTheme.Dark -> true
                AppTheme.System -> isSystemInDarkTheme()
            }
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = CompliTheme.colors.background) {
                AppRootScreen(component)
            }
        }
    }
}
