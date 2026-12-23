package org.example.project.chat.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.example.project.chat.domain.ChatTemplate
import org.example.project.ui.components.actions.CompliTextButton
import org.example.project.ui.components.containers.CompliBottomSheet
import org.example.project.ui.theme.CompliTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatTemplateInfoSheet(template: ChatTemplate, onDismiss: () -> Unit) {
    CompliBottomSheet(
        onDismissRequest = onDismiss,
        title = { Text("Информация о шаблоне") },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(CompliTheme.spacing.medium),
        ) {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(CompliTheme.spacing.medium)) {
                    Text(template.title, style = CompliTheme.typography.titleLarge)
                    Text(
                        "Категория: ${template.category.ifBlank { "Без категории" }}",
                        style = CompliTheme.typography.bodyMedium,
                    )
                    Text(
                        if (template.isLocal) "Локальный шаблон" else "Шаблон из каталога",
                        style = CompliTheme.typography.labelMedium,
                        color = CompliTheme.colors.onSurfaceVariant,
                    )
                    Text(
                        if (template.isLocal) "Инструкция для модели" else "Описание",
                        style = CompliTheme.typography.titleSmall,
                    )
                    Text(
                        template.description.ifBlank { "Описание не указано" },
                        style = CompliTheme.typography.bodyMedium,
                    )
                }
            }
            CompliTextButton("Закрыть", onDismiss, modifier = Modifier.fillMaxWidth())
        }
    }
}
