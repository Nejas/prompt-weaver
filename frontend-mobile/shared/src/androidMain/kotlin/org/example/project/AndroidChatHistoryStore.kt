package org.example.project

import android.content.Context
import org.example.project.chat.data.ChatHistoryStore
import org.example.project.chat.data.DataStoreChatHistoryStore

class AndroidChatHistoryStore(context: Context) : ChatHistoryStore by getStore(context) {
    companion object {
        private var instance: ChatHistoryStore? = null
        @Synchronized
        private fun getStore(context: Context): ChatHistoryStore =
            instance ?: DataStoreChatHistoryStore.create(
                context.applicationContext.noBackupFilesDir.resolve("chat_history.preferences_pb").absolutePath,
            ).also { instance = it }
    }
}
