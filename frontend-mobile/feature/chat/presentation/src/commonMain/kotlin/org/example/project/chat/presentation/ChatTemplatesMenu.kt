package org.example.project.chat.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.example.project.chat.domain.ChatTemplate
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.example.project.ui.components.actions.CompliButton
import org.example.project.ui.components.actions.CompliButtonDefaults
import org.example.project.ui.components.actions.CompliIconButton
import org.example.project.ui.components.actions.CompliTextButton
import org.example.project.ui.theme.CompliTheme
import org.example.project.ui.components.icons.CompliIcon
import org.example.project.ui.components.icons.CompliIconType

@Composable
internal fun ChatTemplatesMenu(state: ChatState, onIntent: (ChatIntent) -> Unit, modifier: Modifier = Modifier) {
    var inspectedTemplate by remember { mutableStateOf<ChatTemplate?>(null) }
    inspectedTemplate?.let { template ->
        ChatTemplateInfoSheet(template, onDismiss = { inspectedTemplate = null })
    }
    Column(modifier.fillMaxWidth()) {
        state.historyError?.let {
            Text(it, Modifier.padding(horizontal = CompliTheme.spacing.large), style = CompliTheme.typography.bodySmall)
            CompliTextButton("Повторить сохранение истории", { onIntent(ChatIntent.RetryHistory) })
        }
        if (state.generationContext != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = CompliTheme.spacing.large, end = CompliTheme.spacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Применён шаблон: ${state.appliedTemplateTitle ?: "из каталога"}",
                    Modifier.weight(1f), style = CompliTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                CompliIconButton(
                    onClick = { onIntent(ChatIntent.ClearTemplateInstruction) },
                    contentDescription = "Убрать шаблон",
                    colors = CompliButtonDefaults.textColors(), size = 48.dp,
                ) { CompliIcon(CompliIconType.Close, contentDescription = null) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = CompliTheme.spacing.large),
                horizontalArrangement = Arrangement.spacedBy(CompliTheme.spacing.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.templateCategories.isEmpty()) {
                    item {
                        Text(
                            if (state.templatesLoading) "Загружаем категории…" else "Категории шаблонов",
                            style = CompliTheme.typography.labelMedium,
                            color = CompliTheme.colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                items(state.templateCategories, key = { it.name }) { category ->
                    TemplateChoiceChip(
                        label = category.name.ifBlank { "Без категории" },
                        selected = state.selectedCategory == category.name,
                        onClick = { onIntent(ChatIntent.SelectCategory(category.name)) },
                    )
                }
            }
            CompliIconButton(
                onClick = { onIntent(ChatIntent.ShowTemplateForm) },
                contentDescription = "Создать шаблон или категорию",
                modifier = Modifier.padding(end = CompliTheme.spacing.small),
                colors = CompliButtonDefaults.textColors(),
                size = 48.dp,
            ) { CompliIcon(CompliIconType.Add, contentDescription = null) }
        }
        state.templatesError?.let { error ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = CompliTheme.spacing.large),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(error, Modifier.weight(1f), style = CompliTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                CompliIconButton(
                    onClick = { onIntent(ChatIntent.RetryTemplates) },
                    contentDescription = "Повторить загрузку шаблонов",
                    colors = CompliButtonDefaults.textColors(), size = 48.dp,
                ) { CompliIcon(CompliIconType.Refresh, contentDescription = null) }
            }
        }
        state.selectedCategory?.let { categoryName ->
            val templates = state.templateCategories.firstOrNull { it.name == categoryName }?.templates.orEmpty()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                key(categoryName) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = CompliTheme.spacing.large),
                        horizontalArrangement = Arrangement.spacedBy(CompliTheme.spacing.small),
                    ) {
                        if (templates.isEmpty()) {
                            item {
                                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                                    Text("В категории пока нет шаблонов", style = CompliTheme.typography.bodySmall, maxLines = 1)
                                }
                            }
                        }
                        items(templates, key = { "${it.isLocal}-${it.id}" }) { template ->
                            TemplateChoiceChip(
                                label = template.title,
                                selected = state.selectedTemplate?.id == template.id,
                                onClick = { onIntent(ChatIntent.SelectTemplate(template.id)) },
                                onLongClick = { inspectedTemplate = template },
                            )
                        }
                    }
                }
                if (state.selectedTemplate != null) {
                    CompliIconButton(
                        onClick = { onIntent(ChatIntent.UseSelectedTemplate) },
                        contentDescription = if (state.selectedTemplate.isLocal) "Применить инструкцию" else "Открыть выбранный шаблон",
                        modifier = Modifier.padding(end = CompliTheme.spacing.small),
                        colors = CompliButtonDefaults.primaryColors(), size = 48.dp,
                    ) { CompliIcon(CompliIconType.Forward, contentDescription = null) }
                }
            }
        }
    }
}

@Composable
internal fun TemplateChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    // Leave room for the expanded touch target while keeping the visible chip small.
    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        CompliButton(
            onClick = onClick,
            modifier = Modifier.widthIn(max = 180.dp).semantics { this.selected = selected },
            enabled = enabled,
            onLongClick = onLongClick,
            onLongClickLabel = if (onLongClick != null) "Информация о шаблоне" else null,
            colors = if (selected) CompliButtonDefaults.primaryColors() else CompliButtonDefaults.tonalColors(),
            minHeight = 32.dp,
            contentPadding = PaddingValues(horizontal = CompliTheme.spacing.medium, vertical = CompliTheme.spacing.extraSmall),
        ) {
            Text(label, style = CompliTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
