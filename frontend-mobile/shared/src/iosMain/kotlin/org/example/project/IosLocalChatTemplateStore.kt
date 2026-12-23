package org.example.project

import kotlinx.cinterop.ExperimentalForeignApi
import org.example.project.chat.data.DataStoreLocalChatTemplateStore
import org.example.project.chat.data.LocalChatTemplateStore
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSUserDefaults

class IosLocalChatTemplateStore : LocalChatTemplateStore by iosTemplateStore

@OptIn(ExperimentalForeignApi::class)
private val iosTemplateStore: LocalChatTemplateStore by lazy {
    val directoryUrl = requireNotNull(NSFileManager.defaultManager.URLForDirectory(
        directory = NSApplicationSupportDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null,
    ))
    val fileUrl = requireNotNull(directoryUrl.URLByAppendingPathComponent("chat_templates.preferences_pb"))
    val path = requireNotNull(fileUrl.path)
    // Ensure local user templates are excluded from iCloud backups.
    directoryUrl.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    fileUrl.setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    val legacy = NSUserDefaults.standardUserDefaults
    DataStoreLocalChatTemplateStore.create(
        path = path,
        readLegacy = { legacy.stringForKey("chat_templates") },
        clearLegacy = { legacy.removeObjectForKey("chat_templates") },
    )
}
