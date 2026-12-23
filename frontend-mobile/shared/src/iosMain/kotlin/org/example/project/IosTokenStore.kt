package org.example.project

import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.example.project.auth.domain.SessionTokens
import org.example.project.auth.domain.TokenStore
import platform.CoreFoundation.*
import platform.Foundation.*
import platform.Security.*
import platform.posix.memcpy

@OptIn(ExperimentalForeignApi::class)
class IosTokenStore : TokenStore {
    private companion object {
        val mutex = Mutex()
        const val INSTALL_MARKER_KEY = "org.example.project.session.initialized"
    }

    private inline fun <T> withQuery(block: (CFMutableDictionaryRef?) -> T): T {
        val service = CFBridgingRetain("org.example.project.session")
        val account = CFBridgingRetain("tokens")
        val query = CFDictionaryCreateMutable(kCFAllocatorDefault, 0, null, null)
        try {
            CFDictionarySetValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionarySetValue(query, kSecAttrService, service)
            CFDictionarySetValue(query, kSecAttrAccount, account)
            CFDictionarySetValue(query, kSecAttrSynchronizable, kCFBooleanFalse)
            return block(query)
        } finally {
            CFRelease(query)
            CFBridgingRelease(service)
            CFBridgingRelease(account)
        }
    }

    /** Keychain entries persist across app uninstalls on iOS; purge stale tokens on fresh install. */
    private fun ensureFreshInstallCheckedLocked() {
        val defaults = NSUserDefaults.standardUserDefaults
        if (!defaults.boolForKey(INSTALL_MARKER_KEY)) {
            deleteLocked()
            defaults.setBool(true, forKey = INSTALL_MARKER_KEY)
        }
    }

    override suspend fun read(): SessionTokens? = withContext(Dispatchers.Default) {
        mutex.withLock {
            ensureFreshInstallCheckedLocked()
            withQuery { query ->
                memScoped {
                    CFDictionarySetValue(query, kSecReturnData, kCFBooleanTrue)
                    CFDictionarySetValue(query, kSecMatchLimit, kSecMatchLimitOne)
                    val result = alloc<CFTypeRefVar>()
                    val status = SecItemCopyMatching(query, result.ptr)
                    if (status == errSecItemNotFound) return@withQuery null
                    if (status == errSecInteractionNotAllowed) {
                        throw IllegalStateException("Keychain is locked (errSecInteractionNotAllowed)")
                    }
                    check(status == errSecSuccess) { "Keychain read failed: $status" }
                    val data = CFBridgingRelease(result.value) as? NSData ?: run {
                        clearCorruptedLocked()
                        return@withQuery null
                    }
                    val bytes = data.toByteArray()
                    try {
                        val decoded = decodePayload(bytes, data)
                        if (decoded == null) {
                            clearCorruptedLocked()
                            return@withQuery null
                        }
                        if (decoded.wasLegacy) {
                            runCatching { writeLocked(decoded.tokens) }
                        }
                        decoded.tokens
                    } finally {
                        bytes.fill(0)
                    }
                }
            }
        }
    }

    override suspend fun write(tokens: SessionTokens): Unit = withContext(Dispatchers.Default) {
        mutex.withLock {
            ensureFreshInstallCheckedLocked()
            writeLocked(tokens)
        }
    }

    private fun writeLocked(tokens: SessionTokens) {
        val bytes = SessionTokenCodec.encode(tokens)
        try {
            val data = bytes.toNSData()
            val value = CFBridgingRetain(data)
            try {
                withQuery { query ->
                    val update = CFDictionaryCreateMutable(kCFAllocatorDefault, 0, null, null)
                    try {
                        CFDictionarySetValue(update, kSecValueData, value)
                        CFDictionarySetValue(update, kSecAttrAccessible, kSecAttrAccessibleWhenUnlockedThisDeviceOnly)
                        var status = SecItemUpdate(query, update)
                        if (status == errSecItemNotFound) {
                            CFDictionarySetValue(query, kSecValueData, value)
                            CFDictionarySetValue(query, kSecAttrAccessible, kSecAttrAccessibleWhenUnlockedThisDeviceOnly)
                            status = SecItemAdd(query, null)
                            if (status == errSecDuplicateItem) {
                                deleteLocked()
                                status = SecItemAdd(query, null)
                            }
                        } else if (status != errSecSuccess && status != errSecInteractionNotAllowed) {
                            // Accessibility attribute transitions can require delete + re-add on some iOS builds.
                            deleteLocked()
                            CFDictionarySetValue(query, kSecValueData, value)
                            CFDictionarySetValue(query, kSecAttrAccessible, kSecAttrAccessibleWhenUnlockedThisDeviceOnly)
                            status = SecItemAdd(query, null)
                        }
                        if (status == errSecInteractionNotAllowed) {
                            throw IllegalStateException("Keychain is locked (errSecInteractionNotAllowed)")
                        }
                        check(status == errSecSuccess) { "Keychain write failed: $status" }
                    } finally {
                        CFRelease(update)
                    }
                }
            } finally {
                CFBridgingRelease(value)
            }
        } finally {
            bytes.fill(0)
        }
    }

    override suspend fun clear(): Unit = withContext(Dispatchers.Default) {
        mutex.withLock {
            deleteLocked()
        }
    }

    private fun deleteLocked() {
        withQuery { query ->
            val status = SecItemDelete(query)
            check(status == errSecSuccess || status == errSecItemNotFound) { "Keychain delete failed: $status" }
        }
    }

    private fun clearCorruptedLocked() {
        runCatching { deleteLocked() }
    }

    private class DecodedPayload(val tokens: SessionTokens, val wasLegacy: Boolean)

    private fun decodePayload(bytes: ByteArray, data: NSData): DecodedPayload? {
        runCatching { SessionTokenCodec.decode(bytes) }.getOrNull()?.let {
            return DecodedPayload(it, wasLegacy = false)
        }
        // Legacy newline-delimited fallback for seamless upgrade from older installs.
        val text = NSString.create(data, NSUTF8StringEncoding) as? String ?: return null
        val parts = text.split('\n')
        if ((parts.size != 3 && parts.size != 4) || parts[0].isBlank() || parts[1].isBlank()) return null
        val expiresIn = parts[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val expiresAt = parts.getOrNull(3)?.takeIf { it.isNotEmpty() }?.toLongOrNull()?.takeIf { it > 0L }
        return DecodedPayload(SessionTokens(parts[0], parts[1], expiresIn, expiresAt), wasLegacy = true)
    }

    private fun ByteArray.toNSData(): NSData = usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
    }

    private fun NSData.toByteArray(): ByteArray {
        val length = this.length.toInt()
        if (length == 0) return ByteArray(0)
        val result = ByteArray(length)
        result.usePinned { pinned ->
            memcpy(pinned.addressOf(0), this.bytes, this.length)
        }
        return result
    }
}
