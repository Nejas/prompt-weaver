package org.example.project

import kotlinx.cinterop.ExperimentalForeignApi
import org.example.project.chat.data.ChatHistoryStore
import org.example.project.chat.data.DataStoreChatHistoryStore
import platform.Foundation.*

class IosChatHistoryStore : ChatHistoryStore by iosHistoryStore

@OptIn(ExperimentalForeignApi::class)
private val iosHistoryStore: ChatHistoryStore by lazy {
    val directory = requireNotNull(NSFileManager.defaultManager.URLForDirectory(
        directory = NSApplicationSupportDirectory, inDomain = NSUserDomainMask,
        appropriateForURL = null, create = true, error = null,
    )?.path)
    DataStoreChatHistoryStore.create("$directory/chat_history.preferences_pb")
}
