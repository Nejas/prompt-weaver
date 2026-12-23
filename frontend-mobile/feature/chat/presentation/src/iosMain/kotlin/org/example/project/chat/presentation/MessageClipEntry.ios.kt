package org.example.project.chat.presentation

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun messageClipEntry(text: String): ClipEntry = ClipEntry.withPlainText(text)
