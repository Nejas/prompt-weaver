package org.example.project

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.example.project.auth.domain.SessionTokens
import org.example.project.auth.domain.TokenStore
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The encrypted token pair is stored outside Android automatic backup. */
class AndroidTokenStore(context: Context) : TokenStore {
    private val appContext = context.applicationContext ?: context
    private val directory = context.noBackupFilesDir
    private val file = File(directory, "auth-session")
    private val atomicFile = android.util.AtomicFile(file)
    private val alias = "prompt-weaver-session-v2"
    private val legacyAlias = "prompt-weaver-session-v1"

    // All instances address the same file and Keystore alias in this process.
    private companion object {
        val mutex = Mutex()
        const val ENVELOPE_VERSION: Byte = 2
        const val GCM_TAG_BITS = 128
        const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
        const val LEGACY_IV_BYTES = 12
        val AAD_V2 = "prompt-weaver-session-v2".toByteArray(Charsets.UTF_8)
    }

    private fun key(keyAlias: String, create: Boolean): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        if (!create) return null
        return generateKeyLocked(keyAlias)
    }

    private fun generateKeyLocked(keyAlias: String): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        ) {
            try {
                return generateAesKey(keyAlias, strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // Fall back to standard TEE-backed AndroidKeyStore key.
            } catch (_: ProviderException) {
                // Some OEM StrongBox HALs report unavailability via ProviderException.
            }
        }
        return generateAesKey(keyAlias, strongBox = false)
    }

    private fun generateAesKey(keyAlias: String, strongBox: Boolean): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            val builder = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                builder.setUnlockedDeviceRequired(true)
                if (strongBox) {
                    builder.setIsStrongBoxBacked(true)
                }
            }
            init(builder.build())
            generateKey()
        }

    private fun deleteKeyLocked(keyAlias: String) {
        runCatching {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias(keyAlias)) {
                store.deleteEntry(keyAlias)
            }
        }
    }

    override suspend fun write(tokens: SessionTokens): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            writeLocked(tokens)
        }
    }

    private fun writeLocked(tokens: SessionTokens) {
        val plaintext = SessionTokenCodec.encode(tokens)
        try {
            val envelope = encryptV2WithRecoveryLocked(plaintext)
            val payload = Base64.encodeToString(envelope, Base64.NO_WRAP).toByteArray(Charsets.UTF_8)
            val output = atomicFile.startWrite()
            try {
                output.write(payload)
                atomicFile.finishWrite(output)
            } catch (error: Exception) {
                atomicFile.failWrite(output)
                throw error
            }
        } finally {
            plaintext.fill(0)
        }
    }

    private fun encryptV2WithRecoveryLocked(plaintext: ByteArray): ByteArray {
        return try {
            encryptV2Locked(plaintext)
        } catch (_: GeneralSecurityException) {
            deleteKeyLocked(alias)
            encryptV2Locked(plaintext)
        } catch (_: ProviderException) {
            deleteKeyLocked(alias)
            encryptV2Locked(plaintext)
        }
    }

    private fun encryptV2Locked(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, requireNotNull(key(alias, create = true)))
        cipher.updateAAD(AAD_V2)
        val iv = cipher.iv
        require(iv.size in 12..32) { "Unexpected GCM IV length: ${iv.size}" }
        val ciphertext = cipher.doFinal(plaintext)
        val envelope = ByteArray(2 + iv.size + ciphertext.size)
        envelope[0] = ENVELOPE_VERSION
        envelope[1] = iv.size.toByte()
        iv.copyInto(envelope, 2)
        ciphertext.copyInto(envelope, 2 + iv.size)
        return envelope
    }

    override suspend fun read(): SessionTokens? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val stored = try {
                atomicFile.readFully()
            } catch (error: FileNotFoundException) {
                if (file.exists() || File(directory, "auth-session.bak").exists()) throw error
                return@withLock null
            }
            val encrypted = try {
                Base64.decode(stored, Base64.NO_WRAP)
            } catch (_: IllegalArgumentException) {
                clearCorruptedLocked()
                return@withLock null
            }

            try {
                if (encrypted.size >= 2 && encrypted[0] == ENVELOPE_VERSION) {
                    return@withLock decryptV2(encrypted)
                }
                decryptLegacyV1(encrypted)?.also { migrated ->
                    runCatching {
                        writeLocked(migrated)
                        deleteKeyLocked(legacyAlias)
                    }
                }
            } catch (_: GeneralSecurityException) {
                clearCorruptedLocked(deleteKeys = true)
                null
            } catch (_: ProviderException) {
                clearCorruptedLocked(deleteKeys = true)
                null
            } catch (_: IllegalArgumentException) {
                clearCorruptedLocked()
                null
            } catch (_: EOFException) {
                clearCorruptedLocked()
                null
            }
        }
    }

    override suspend fun clear(): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            clearFilesLocked()
            deleteKeyLocked(legacyAlias)
        }
    }

    private fun decryptV2(encrypted: ByteArray): SessionTokens? {
        val ivLen = encrypted[1].toInt() and 0xFF
        if (ivLen !in 12..32 || encrypted.size < 2 + ivLen + GCM_TAG_BYTES) {
            clearCorruptedLocked()
            return null
        }
        val secretKey = key(alias, create = false) ?: run {
            clearCorruptedLocked()
            return null
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey,
            GCMParameterSpec(GCM_TAG_BITS, encrypted, 2, ivLen),
        )
        cipher.updateAAD(AAD_V2)
        val plaintext = cipher.doFinal(encrypted, 2 + ivLen, encrypted.size - 2 - ivLen)
        return try {
            SessionTokenCodec.decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun decryptLegacyV1(encrypted: ByteArray): SessionTokens? {
        if (encrypted.size < LEGACY_IV_BYTES + GCM_TAG_BYTES) {
            clearCorruptedLocked()
            return null
        }
        val secretKey = key(legacyAlias, create = false) ?: run {
            clearCorruptedLocked()
            return null
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            secretKey,
            GCMParameterSpec(GCM_TAG_BITS, encrypted, 0, LEGACY_IV_BYTES),
        )
        val plaintext = cipher.doFinal(encrypted, LEGACY_IV_BYTES, encrypted.size - LEGACY_IV_BYTES)
        return try {
            DataInputStream(ByteArrayInputStream(plaintext)).use {
                val accessToken = it.readUTF()
                val refreshToken = it.readUTF()
                val expiresIn = it.readInt()
                val expiresAt = if (it.available() >= Long.SIZE_BYTES) it.readLong().takeIf { ts -> ts > 0L } else null
                SessionTokens(accessToken, refreshToken, expiresIn, expiresAt)
            }
        } finally {
            plaintext.fill(0)
        }
    }

    private fun clearCorruptedLocked(deleteKeys: Boolean = false) {
        runCatching { clearFilesLocked() }
        if (deleteKeys) {
            deleteKeyLocked(alias)
            deleteKeyLocked(legacyAlias)
        }
    }

    private fun clearFilesLocked() {
        atomicFile.delete()
        val sessionFiles = listOf(file, File(directory, "auth-session.bak"), File(directory, "auth-session.new"))
        // AtomicFile versions differ in which backup files they remove.
        sessionFiles.forEach { if (it.exists()) it.delete() }
        if (sessionFiles.any { it.exists() }) {
            throw IOException("Could not remove all session files")
        }
    }
}
