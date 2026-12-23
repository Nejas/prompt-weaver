package org.example.project

import org.example.project.auth.domain.SessionTokens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SessionTokenCodecTest {
    @Test
    fun roundTripsTokensIncludingNewlinesAndUnicode() {
        val original = SessionTokens(
            accessToken = "access.token\nwith-newline-и-юникодом",
            refreshToken = "refresh\ntoken\tvalue",
            expiresIn = 900,
            expiresAtEpochMillis = 1_800_000_000_000L,
        )
        val encoded = SessionTokenCodec.encode(original)
        val decoded = SessionTokenCodec.decode(encoded)

        assertEquals(original.accessToken, decoded.accessToken)
        assertEquals(original.refreshToken, decoded.refreshToken)
        assertEquals(original.expiresIn, decoded.expiresIn)
        assertEquals(original.expiresAtEpochMillis, decoded.expiresAtEpochMillis)
    }

    @Test
    fun roundTripsNullExpiry() {
        val original = SessionTokens("access", "refresh", 60, null)
        val decoded = SessionTokenCodec.decode(SessionTokenCodec.encode(original))
        assertEquals(null, decoded.expiresAtEpochMillis)
    }

    @Test
    fun rejectsCorruptedOrTruncatedPayloads() {
        val valid = SessionTokenCodec.encode(SessionTokens("access", "refresh", 900, 12345L))
        assertFailsWith<IllegalArgumentException> { SessionTokenCodec.decode(ByteArray(0)) }
        assertFailsWith<IllegalArgumentException> { SessionTokenCodec.decode(valid.copyOf(valid.size - 1)) }
        val badMagic = valid.copyOf().also { it[0] = 'X'.code.toByte() }
        assertFailsWith<IllegalArgumentException> { SessionTokenCodec.decode(badMagic) }
    }
}
