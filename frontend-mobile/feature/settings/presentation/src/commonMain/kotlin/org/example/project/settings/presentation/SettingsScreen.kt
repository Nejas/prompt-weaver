package org.example.project.settings.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.example.project.settings.domain.AppTheme
import org.example.project.settings.domain.SettingsSnapshot
import org.example.project.settings.domain.SettingsStorageError
import org.example.project.settings.presentation.generated.resources.*
import org.example.project.ui.components.actions.CompliButtonDefaults
import org.example.project.ui.components.actions.CompliIconButton
import org.example.project.ui.components.actions.CompliTextButton
import org.example.project.ui.components.containers.CompliSurface
import org.example.project.ui.components.inputs.CompliSwitchRow
import org.example.project.ui.theme.CompliTheme
import org.example.project.ui.components.icons.CompliIcon
import org.example.project.ui.components.icons.CompliIconType
import org.jetbrains.compose.resources.stringResource

@Composable
fun SettingsScreen(component: SettingsComponent) {
    val state by component.state.collectAsState()
    SettingsScreenContent(state, component::onIntent)
}

@Composable
fun SettingsScreenContent(snapshot: SettingsSnapshot, onIntent: (SettingsIntent) -> Unit) {
    val state = snapshot.settings
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CompliIconButton(
                onClick = { onIntent(SettingsIntent.Back) },
                contentDescription = stringResource(Res.string.settings_back),
                colors = CompliButtonDefaults.textColors(),
            ) {
                CompliIcon(CompliIconType.Back, contentDescription = null)
            }
            Spacer(Modifier.width(12.dp))
            Text(stringResource(Res.string.settings_title), style = CompliTheme.typography.titleLarge)
        }

        if (snapshot.error != null) {
            Text(
                if (snapshot.error == SettingsStorageError.READ) "Не удалось прочитать настройки. Изменения пока недоступны."
                else "Не удалось сохранить изменение. Повторите выбор.",
                color = CompliTheme.colors.rejected
            )
            CompliTextButton("Повторить загрузку", onClick = { onIntent(SettingsIntent.Retry) })
        }

        SettingsSection(stringResource(Res.string.settings_appearance)) {
            ThemeChoices(state.theme) { onIntent(SettingsIntent.SelectTheme(it)) }
            Text(stringResource(Res.string.settings_font), style = CompliTheme.typography.titleSmall)
            Text(stringResource(Res.string.settings_font_value), color = CompliTheme.colors.onSurfaceVariant)
            Text(stringResource(Res.string.settings_text_size, state.textSize), style = CompliTheme.typography.titleSmall)
            Slider(
                value = state.textSize.toFloat(),
                onValueChange = { onIntent(SettingsIntent.ChangeTextSize(it.toInt())) },
                valueRange = 12f..22f
            )
            Text(
                stringResource(Res.string.settings_preview),
                style = CompliTheme.typography.bodyMedium.copy(fontSize = CompliTheme.typography.bodyMedium.fontSize)
            )
        }

        SettingsSection(stringResource(Res.string.settings_templates)) {
            SettingRow(
                stringResource(Res.string.settings_ready_templates),
                stringResource(Res.string.settings_ready_templates_subtitle)
            )
            SettingRow(
                stringResource(Res.string.settings_my_templates),
                stringResource(Res.string.settings_my_templates_subtitle)
            )
            SettingRow(
                stringResource(Res.string.settings_my_categories),
                stringResource(Res.string.settings_my_categories_subtitle)
            )
        }

        SettingsSection(stringResource(Res.string.settings_chat)) {
            CompliSwitchRow(
                checked = state.saveHistory,
                onCheckedChange = { onIntent(SettingsIntent.SetSaveHistory(it)) },
                title = stringResource(Res.string.settings_save_history)
            )
            Text(
                "При выключении новые сообщения не сохраняются. Ранее сохранённая история остаётся на устройстве.",
                style = CompliTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = CompliTheme.typography.titleSmall, color = CompliTheme.colors.onSurfaceVariant)
        CompliSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

@Composable
private fun ThemeChoices(selected: AppTheme, select: (AppTheme) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AppTheme.entries.forEach { theme ->
            FilterChip(
                selected = selected == theme,
                onClick = { select(theme) },
                label = {
                    Text(
                        stringResource(
                            when (theme) {
                                AppTheme.Light -> Res.string.settings_theme_light
                                AppTheme.Dark -> Res.string.settings_theme_dark
                                AppTheme.System -> Res.string.settings_theme_system
                            }
                        )
                    )
                }
            )
        }
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String) {
    Column {
        Text(title, style = CompliTheme.typography.titleSmall)
        Text(subtitle, style = CompliTheme.typography.bodySmall, color = CompliTheme.colors.onSurfaceVariant)
    }
}
