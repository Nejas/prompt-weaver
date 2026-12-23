package org.example.project

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import org.example.project.auth.domain.SessionRecoveryError
import org.example.project.ui.components.actions.CompliPrimaryButton
import org.example.project.ui.components.actions.CompliTextButton
import org.example.project.ui.components.feedback.CompliContentState
import org.example.project.ui.components.feedback.CompliContentStateType
import org.example.project.ui.components.feedback.CompliPullToRefreshBox
import org.example.project.ui.theme.CompliTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartupScreen(state: StartupState, onIntent: (StartupIntent) -> Unit) {
    CompliPullToRefreshBox(
        isRefreshing = state.isLoading,
        onRefresh = { onIntent(StartupIntent.Retry) },
        modifier = Modifier.fillMaxSize().background(CompliTheme.colors.background).safeDrawingPadding(),
    ) {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                CompliContentState(
                    state = if (state.error == null) CompliContentStateType.Empty else CompliContentStateType.Error,
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                    title = {
                        Text(when (state.error) {
                            null -> "Подключаемся…"
                            SessionRecoveryError.OFFLINE -> "Нет подключения к интернету"
                            SessionRecoveryError.TIMEOUT -> "Сервер не отвечает"
                            SessionRecoveryError.CONNECTION -> "Не удалось подключиться"
                            SessionRecoveryError.SERVICE_UNAVAILABLE -> "Ошибка сервера"
                            SessionRecoveryError.LOCAL_STORAGE -> "Не удалось открыть сессию"
                            SessionRecoveryError.UNEXPECTED -> "Не удалось запустить приложение"
                        }, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = CompliTheme.typography.titleMedium)
                    },
                    description = {
                        Text(when (state.error) {
                            null -> "Проверяем сохранённую сессию"
                            SessionRecoveryError.OFFLINE -> "Подключитесь к Wi-Fi или мобильной сети."
                            SessionRecoveryError.TIMEOUT -> "Попробуйте ещё раз немного позже."
                            SessionRecoveryError.CONNECTION -> "Не удалось установить соединение. Повторите попытку."
                            SessionRecoveryError.SERVICE_UNAVAILABLE -> "Попробуйте ещё раз немного позже."
                            SessionRecoveryError.LOCAL_STORAGE -> "Не удалось обработать сохранённую сессию. Повторите попытку или войдите заново."
                            SessionRecoveryError.UNEXPECTED -> "Не удалось проверить сессию. Повторите попытку или войдите заново."
                        }, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = CompliTheme.typography.bodySmall)
                    },
                    action = if (state.error == null) null else {
                        {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CompliPrimaryButton("Повторить", { onIntent(StartupIntent.Retry) }, enabled = !state.isLoading)
                                if (state.error == SessionRecoveryError.LOCAL_STORAGE || state.error == SessionRecoveryError.UNEXPECTED) {
                                    Spacer(Modifier.height(8.dp))
                                    CompliTextButton(
                                        text = "Войти заново",
                                        onClick = { onIntent(StartupIntent.ResetSession) },
                                        enabled = !state.isLoading,
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}
