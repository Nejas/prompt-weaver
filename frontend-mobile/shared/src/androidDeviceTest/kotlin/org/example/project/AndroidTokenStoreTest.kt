package org.example.project

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AndroidTokenStoreTest {
    private val names = listOf("auth-session", "auth-session.bak", "auth-session.new")

    private fun withStore(test: (AndroidTokenStore, File) -> Unit) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(app.noBackupFilesDir, "token-clear-test-${java.util.UUID.randomUUID()}")
        check(directory.mkdir())
        val context = object : ContextWrapper(app) {
            override fun getNoBackupFilesDir(): File = directory
        }
        try {
            test(AndroidTokenStore(context), directory)
        } finally {
            // Only the unique test directory is removed; the real session is untouched.
            directory.deleteRecursively()
        }
    }

    @Test fun clearRemovesBaseAndBackupFilesAndIsIdempotent() = withStore { store, directory ->
        names.forEach { File(directory, it).writeText("test-encrypted-payload") }
        val unrelated = File(directory, "unrelated").apply { writeText("keep") }
        runBlocking {
            store.clear()
            store.clear()
        }
        names.forEach { assertFalse(File(directory, it).exists()) }
        assertTrue(unrelated.exists())
    }

    @Test fun clearReportsEveryUndeletableSessionPath() {
        for (name in names) withStore { store, directory ->
            // A nonempty directory makes File.delete fail reliably without chmod/root assumptions.
            val remaining = File(directory, name).apply { check(mkdir()) }
            File(remaining, "blocker").writeText("test")
            var failure: IOException? = null
            try { runBlocking { store.clear() } }
            catch (error: IOException) { failure = error }
            assertNotNull("clear must report a remaining $name", failure)
            assertTrue(remaining.exists())
        }
    }
}
