package org.example.project

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.example.project.auth.domain.SessionRecoveryError
import org.example.project.ui.components.actions.CompliPrimaryButton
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
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
            item {
                CompliContentState(
                    state = if (state.error == null) CompliContentStateType.Empty else CompliContentStateType.Error,
                    modifier = Modifier.fillMaxWidth(),
                    title = {
                        Text(when (state.error) {
                            null -> "Подключаемся…"
                            SessionRecoveryError.SERVICE_UNAVAILABLE -> "Не удалось подключиться"
                            SessionRecoveryError.LOCAL_STORAGE -> "Не удалось открыть сессию"
                            SessionRecoveryError.UNEXPECTED -> "Не удалось запустить приложение"
                        })
                    },
                    description = {
                        Text(when (state.error) {
                            null -> "Проверяем сохранённую сессию"
                            SessionRecoveryError.SERVICE_UNAVAILABLE -> "Проверьте подключение к интернету и повторите попытку. Сервер также может быть временно недоступен."
                            SessionRecoveryError.LOCAL_STORAGE -> "Не удалось обработать сохранённую сессию. Повторите попытку."
                            SessionRecoveryError.UNEXPECTED -> "Не удалось проверить сессию. Повторите попытку."
                        })
                    },
                    action = if (state.error == null) null else {
                        {
                            CompliPrimaryButton("Повторить", { onIntent(StartupIntent.Retry) }, enabled = !state.isLoading)
                        }
                    },
                )
            }
        }
    }
}
