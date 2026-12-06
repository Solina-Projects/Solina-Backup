/*
 * Solina Backup: unit tests for the self-describing KDF header of encrypted
 * archives.
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.utils

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * New backups record their PBKDF2 parameters inside the archive itself, so a
 * restore never depends on the `.kdf` marker file: if writing the marker
 * fails, the archive is still opened with the key it was encrypted with and
 * never with the legacy iteration count.
 */
class KdfHeaderTest {

    private val payload = ByteArray(2 * 1024) { (it * 31).toByte() }

    private fun archiveBytes(withHeader: Boolean, iterations: Int = CURRENT_KDF_ITERATIONS) =
        if (withHeader)
            kdfHeaderText(iterations).toByteArray(StandardCharsets.UTF_8) + payload
        else payload

    @Test
    fun `the header records the iteration count and keeps the payload`() {
        val archive = ByteArrayInputStream(archiveBytes(withHeader = true)).readEncryptedHeader()

        assertTrue(archive.hasKdfHeader)
        assertEquals(CURRENT_KDF_ITERATIONS, archive.iterations)
        // The remaining stream must start at the first payload byte, i.e. the
        // ciphertext produced by the backup is untouched by the header.
        assertArrayEquals(payload, archive.stream.readBytes())
    }

    @Test
    fun `an archive without a header is passed through untouched`() {
        val header = ByteArrayInputStream(archiveBytes(withHeader = false)).readEncryptedHeader()

        assertFalse(header.hasKdfHeader)
        assertNull(header.iterations)
        assertArrayEquals(payload, header.stream.readBytes())
    }

    @Test
    fun `a malformed header is not stripped`() {
        val bytes = "SOLINAKDF1:not-a-number\n".toByteArray(StandardCharsets.UTF_8) + payload

        val header = ByteArrayInputStream(bytes).readEncryptedHeader()

        assertNull(header.iterations)
        assertArrayEquals(bytes, header.stream.readBytes())
    }

    @Test
    fun `a header without its newline is not treated as one`() {
        val bytes = "SOLINAKDF1:310000".toByteArray(StandardCharsets.UTF_8)

        val header = ByteArrayInputStream(bytes).readEncryptedHeader()

        assertNull(header.iterations)
        assertArrayEquals(bytes, header.stream.readBytes())
    }

    @Test
    fun `a header written by the backup is parsed back`() {
        val header = ByteArrayInputStream(
            kdfHeaderText().toByteArray(StandardCharsets.UTF_8)
        ).readEncryptedHeader()

        assertEquals(CURRENT_KDF_ITERATIONS, parseKdfIterations(kdfHeaderText()))
        assertEquals(CURRENT_KDF_ITERATIONS, header.iterations)
    }

    /**
     * The header wins over a stale `.kdf` marker, and a missing marker (a
     * failed marker write) can never pull a current archive back to the legacy
     * key: the archive's own header decides.
     */
    @Test
    fun `the header decides when the marker is missing or stale`() {
        assertEquals(
            CURRENT_KDF_ITERATIONS,
            resolveKdfIterations(CURRENT_KDF_ITERATIONS, null)
        )
        assertEquals(
            CURRENT_KDF_ITERATIONS,
            resolveKdfIterations(CURRENT_KDF_ITERATIONS, LEGACY_KDF_ITERATIONS)
        )
    }

    @Test
    fun `only header-less legacy archives fall back to the legacy KDF`() {
        assertEquals(LEGACY_KDF_ITERATIONS, resolveKdfIterations(null, null))
        assertEquals(
            CURRENT_KDF_ITERATIONS,
            resolveKdfIterations(null, CURRENT_KDF_ITERATIONS)
        )
    }
}
