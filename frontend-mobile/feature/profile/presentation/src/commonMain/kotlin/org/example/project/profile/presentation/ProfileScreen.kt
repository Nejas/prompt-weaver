package org.example.project.profile.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.example.project.profile.presentation.generated.resources.*
import org.example.project.ui.components.actions.*
import org.example.project.ui.components.containers.CompliSurface
import org.example.project.ui.theme.CompliTheme
import org.example.project.ui.components.icons.CompliIcon
import org.example.project.ui.components.icons.CompliIconType
import org.example.project.ui.components.feedback.CompliContentState
import org.example.project.ui.components.feedback.CompliContentStateType
import org.jetbrains.compose.resources.stringResource

@Composable
fun ProfileScreen(component: ProfileComponent) {
    val state by component.state.collectAsState()
    ProfileScreenContent(state, component::onIntent)
}

@Composable
fun ProfileScreenContent(state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = CompliTheme.spacing.large),
        verticalArrangement = Arrangement.spacedBy(CompliTheme.spacing.large)
    ) {
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            CompliIconButton(
                onClick = { onIntent(ProfileIntent.Back) },
                contentDescription = stringResource(Res.string.profile_back),
                colors = CompliButtonDefaults.textColors(),
            ) {
                CompliIcon(CompliIconType.Back, contentDescription = null)
            }
            Spacer(Modifier.width(16.dp))
            Text(stringResource(Res.string.profile_title), style = CompliTheme.typography.titleLarge)
        }

        when {
            state.isLoading -> CompliContentState(
                state = CompliContentStateType.Loading,
                modifier = Modifier.fillMaxWidth(),
                title = { Text("Загружаем профиль…") },
            )
            state.error != null -> CompliContentState(
                state = CompliContentStateType.Error,
                modifier = Modifier.fillMaxWidth(),
                title = { Text("Профиль недоступен") },
                description = { Text(state.error) },
                action = {
                    CompliTextButton("Повторить", { onIntent(ProfileIntent.Retry) }, enabled = !state.isLoggingOut)
                },
            )
            state.profile != null -> {
                CompliSurface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), CompliTheme.colors.surfaceContainer) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        CompliSurface(Modifier.size(56.dp), RoundedCornerShape(28.dp), CompliTheme.colors.surfaceContainerHigh) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(state.avatarInitial, style = CompliTheme.typography.titleLarge)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(state.displayName, style = CompliTheme.typography.titleLarge)
                            if (state.email.isNotBlank()) {
                                Text(state.email, style = CompliTheme.typography.labelMedium, color = CompliTheme.colors.onSurfaceVariant)
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(Res.string.profile_main_data), style = CompliTheme.typography.titleSmall, color = CompliTheme.colors.onSurfaceVariant)
                    CompliSurface(Modifier.fillMaxWidth(), RoundedCornerShape(18.dp), CompliTheme.colors.surfaceContainer) {
                        Column {
                            ProfileRow(stringResource(Res.string.profile_first_name), state.firstName.ifBlank { "Не указано" })
                            ProfileRow(stringResource(Res.string.profile_last_name_label), state.lastName.ifBlank { "Не указано" })
                            ProfileRow(stringResource(Res.string.profile_email_label), state.email.ifBlank { "Не указано" }, false)
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(CompliTheme.spacing.medium))

        CompliPrimaryButton(
            text = "Вернуться в чат",
            onClick = { onIntent(ProfileIntent.OpenChat) },
            modifier = Modifier.fillMaxWidth()
        )
        CompliTextButton(text = "Настройки", onClick = { onIntent(ProfileIntent.OpenSettings) }, modifier = Modifier.fillMaxWidth())

        state.logoutError?.let { Text(it, color = CompliTheme.colors.rejected, style = CompliTheme.typography.bodySmall) }
        CompliTextButton(
            text = "Выйти из аккаунта",
            onClick = { onIntent(ProfileIntent.Logout) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isLoggingOut,
            colors = CompliButtonDefaults.destructiveTextColors(),
        )
    }
}

@Composable
private fun ProfileRow(label: String, value: String, divider: Boolean = true) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = CompliTheme.typography.bodySmall, color = CompliTheme.colors.onSurfaceVariant)
        Text(value, style = CompliTheme.typography.bodyLarge)
    }
    if (divider) {
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(CompliTheme.colors.outlineVariant))
    }
}
