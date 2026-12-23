package org.example.project

import org.example.project.auth.domain.SessionTokens

/**
 * Length-prefixed UTF-8 binary codec for [SessionTokens].
 * Supports arbitrary token contents without delimiter collisions or 64 KB writeUTF limits.
 */
internal object SessionTokenCodec {
    private val magic = byteArrayOf('P'.code.toByte(), 'W'.code.toByte(), 'T'.code.toByte(), '2'.code.toByte())
    private const val MAX_TOKEN_BYTES = 1024 * 1024

    fun encode(tokens: SessionTokens): ByteArray {
        require(
            tokens.accessToken.isNotBlank() &&
                tokens.refreshToken.isNotBlank() &&
                tokens.expiresIn in 1..SessionTokens.MAX_EXPIRES_IN_SECONDS,
        ) {
            "Invalid session tokens"
        }
        val accessBytes = tokens.accessToken.encodeToByteArray()
        val refreshBytes = tokens.refreshToken.encodeToByteArray()
        val totalSize = magic.size + 4 + accessBytes.size + 4 + refreshBytes.size + 4 + 8
        val out = ByteArray(totalSize)
        var offset = 0
        try {
            magic.copyInto(out, offset)
            offset += magic.size
            offset = writeInt(out, offset, accessBytes.size)
            accessBytes.copyInto(out, offset)
            offset += accessBytes.size
            offset = writeInt(out, offset, refreshBytes.size)
            refreshBytes.copyInto(out, offset)
            offset += refreshBytes.size
            offset = writeInt(out, offset, tokens.expiresIn)
            writeLong(out, offset, tokens.expiresAtEpochMillis ?: -1L)
            return out
        } finally {
            accessBytes.fill(0)
            refreshBytes.fill(0)
        }
    }

    fun decode(bytes: ByteArray): SessionTokens {
        require(bytes.size >= magic.size + 4 + 4 + 4 + 8) { "Truncated session payload" }
        for (i in magic.indices) {
            require(bytes[i] == magic[i]) { "Unsupported session payload format" }
        }
        var offset = magic.size
        val accessLen = readInt(bytes, offset)
        offset += 4
        require(accessLen in 1..MAX_TOKEN_BYTES && offset + accessLen + 4 + 4 + 8 <= bytes.size) {
            "Invalid access token length"
        }
        val accessToken = bytes.decodeToString(offset, offset + accessLen, throwOnInvalidSequence = true)
        offset += accessLen

        val refreshLen = readInt(bytes, offset)
        offset += 4
        require(refreshLen in 1..MAX_TOKEN_BYTES && offset + refreshLen + 4 + 8 == bytes.size) {
            "Invalid refresh token length"
        }
        val refreshToken = bytes.decodeToString(offset, offset + refreshLen, throwOnInvalidSequence = true)
        offset += refreshLen

        val expiresIn = readInt(bytes, offset)
        offset += 4
        require(expiresIn in 1..SessionTokens.MAX_EXPIRES_IN_SECONDS) { "Invalid expiresIn" }

        val rawExpiresAt = readLong(bytes, offset)
        val expiresAt = rawExpiresAt.takeIf { it > 0L }
        require(accessToken.isNotBlank() && refreshToken.isNotBlank()) { "Blank tokens" }
        return SessionTokens(accessToken, refreshToken, expiresIn, expiresAt)
    }

    private fun writeInt(target: ByteArray, offset: Int, value: Int): Int {
        target[offset] = (value ushr 24).toByte()
        target[offset + 1] = (value ushr 16).toByte()
        target[offset + 2] = (value ushr 8).toByte()
        target[offset + 3] = value.toByte()
        return offset + 4
    }

    private fun readInt(source: ByteArray, offset: Int): Int =
        ((source[offset].toInt() and 0xFF) shl 24) or
            ((source[offset + 1].toInt() and 0xFF) shl 16) or
            ((source[offset + 2].toInt() and 0xFF) shl 8) or
            (source[offset + 3].toInt() and 0xFF)

    private fun writeLong(target: ByteArray, offset: Int, value: Long): Int {
        for (shift in 0 until 8) {
            target[offset + shift] = (value ushr (56 - shift * 8)).toByte()
        }
        return offset + 8
    }

    private fun readLong(source: ByteArray, offset: Int): Long {
        var result = 0L
        for (shift in 0 until 8) {
            result = (result shl 8) or (source[offset + shift].toLong() and 0xFFL)
        }
        return result
    }
}
