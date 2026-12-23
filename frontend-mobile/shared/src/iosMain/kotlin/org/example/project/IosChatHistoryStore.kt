package org.example.project

import kotlinx.cinterop.ExperimentalForeignApi
import org.example.project.chat.data.ChatHistoryStore
import org.example.project.chat.data.DataStoreChatHistoryStore
import platform.Foundation.*

class IosChatHistoryStore : ChatHistoryStore by iosHistoryStore

@OptIn(ExperimentalForeignApi::class)
private val iosHistoryStore: ChatHistoryStore by lazy {
    val directoryUrl = requireNotNull(NSFileManager.defaultManager.URLForDirectory(
        directory = NSApplicationSupportDirectory, inDomain = NSUserDomainMask,
        appropriateForURL = null, create = true, error = null,
    ))
    val fileUrl = requireNotNull(directoryUrl.URLByAppendingPathComponent("chat_history.preferences_pb"))
    val path = requireNotNull(fileUrl.path)
    // Ensure chat history is excluded from iCloud backups.
    directoryUrl.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    fileUrl.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    DataStoreChatHistoryStore.create(path)
}
