package org.example.project.chat.presentation

import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry

internal actual fun messageClipEntry(text: String): ClipEntry =
    ClipEntry(ClipData.newPlainText("", text))
