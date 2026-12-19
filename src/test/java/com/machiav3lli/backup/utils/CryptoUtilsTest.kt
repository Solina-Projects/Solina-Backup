/*
 * Solina Backup: unit tests for the archive encryption helpers.
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.utils

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * The KDF parameters are part of the backup format: new archives use the
 * hardened iteration count and record it in a `.kdf` marker, while archives
 * written by older builds have no marker and must still decrypt with the
 * legacy 2020 iterations.
 */
class CryptoUtilsTest {

    private val salt = "solina-test".toByteArray(StandardCharsets.UTF_8)
    private val iv = ByteArray(12)
    private val payload = "hello solina backup".toByteArray(StandardCharsets.UTF_8)

    private fun encrypt(password: String, iterations: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.encryptStream(password, salt, iv, iterations).use { it.write(payload) }
        return out.toByteArray()
    }

    private fun decrypt(password: String, cipherText: ByteArray, iterations: Int): ByteArray {
        val input = ByteArrayInputStream(cipherText)
        return input.decryptStream(password, salt, iv, iterations).use { it.readBytes() }
    }

    @Test
    fun `archives round trip with the current KDF`() {
        val cipherText = encrypt("correct horse", CURRENT_KDF_ITERATIONS)

        assertArrayEquals(payload, decrypt("correct horse", cipherText, CURRENT_KDF_ITERATIONS))
    }

    @Test
    fun `legacy archives still decrypt with the legacy iteration count`() {
        val cipherText = encrypt("correct horse", LEGACY_KDF_ITERATIONS)

        assertArrayEquals(payload, decrypt("correct horse", cipherText, LEGACY_KDF_ITERATIONS))
    }

    @Test
    fun `the current KDF cannot read a legacy archive`() {
        val cipherText = encrypt("correct horse", LEGACY_KDF_ITERATIONS)

        // GCM's tag check fails only at the end of the stream.
        assertThrows(IOException::class.java) {
            decrypt("correct horse", cipherText, CURRENT_KDF_ITERATIONS)
        }
    }

    @Test
    fun `a wrong password does not decrypt`() {
        val cipherText = encrypt("correct horse", CURRENT_KDF_ITERATIONS)

        assertThrows(IOException::class.java) {
            decrypt("wrong horse", cipherText, CURRENT_KDF_ITERATIONS)
        }
    }

    @Test
    fun `the KDF marker records and parses the iteration count`() {
        assertEquals(CURRENT_KDF_ITERATIONS, parseKdfIterations(kdfMarkerText()))
        assertEquals(
            LEGACY_KDF_ITERATIONS,
            parseKdfIterations("pbkdf2-hmac-sha256:$LEGACY_KDF_ITERATIONS\n")
        )
        assertEquals(CURRENT_KDF_ITERATIONS, parseKdfIterations(kdfMarkerText(310_000)))
    }

    @Test
    fun `an unusable marker falls back to null`() {
        assertNull(parseKdfIterations(null))
        assertNull(parseKdfIterations(""))
        assertNull(parseKdfIterations("garbage"))
        assertNull(parseKdfIterations("pbkdf2-hmac-sha256:12"))
    }
}
