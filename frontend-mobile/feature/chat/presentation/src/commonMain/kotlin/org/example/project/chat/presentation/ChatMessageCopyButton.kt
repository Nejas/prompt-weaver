package org.example.project.chat.presentation

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.example.project.chat.presentation.generated.resources.Res
import org.example.project.chat.presentation.generated.resources.chat_copied
import org.example.project.chat.presentation.generated.resources.chat_copy
import org.example.project.ui.components.actions.CompliIconButton
import org.example.project.ui.components.icons.CompliIcon
import org.example.project.ui.components.icons.CompliIconType
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ChatMessageCopyButton(text: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(copied, text) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    CompliIconButton(
        onClick = {
            scope.launch {
                clipboard.setClipEntry(messageClipEntry(text))
                copied = true
            }
        },
        contentDescription = stringResource(if (copied) Res.string.chat_copied else Res.string.chat_copy),
        shape = RoundedCornerShape(8.dp),
        size = 20.dp,
    ) {
        CompliIcon(
            if (copied) CompliIconType.Check else CompliIconType.Copy,
            contentDescription = null,
            modifier = Modifier.size(10.dp),
        )
    }
}

internal expect fun messageClipEntry(text: String): ClipEntry
