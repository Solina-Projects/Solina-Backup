/*
 * Solina Backup: unit tests for the archive-name classification.
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.utils

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Checksum and KDF markers are only written next to files [isArchive]
 * recognises, so the encrypted (`*.enc`) archives have to be included.
 */
class BackupIntegrityTest {

    @Test
    fun `recognises plain and compressed archives`() {
        assertTrue(BackupIntegrity.isArchive("com.app.tar"))
        assertTrue(BackupIntegrity.isArchive("com.app.tar.gz"))
        assertTrue(BackupIntegrity.isArchive("com.app.tgz"))
        assertTrue(BackupIntegrity.isArchive("com.app.tar.zst"))
    }

    @Test
    fun `recognises password-encrypted archives`() {
        assertTrue(BackupIntegrity.isArchive("com.app.tar.enc"))
        assertTrue(BackupIntegrity.isArchive("com.app.tar.gz.enc"))
        assertTrue(BackupIntegrity.isArchive("com.app.tar.zst.enc"))
    }

    @Test
    fun `ignores properties, sidecars and markers`() {
        assertFalse(BackupIntegrity.isArchive("com.app.properties"))
        assertFalse(BackupIntegrity.isArchive("com.app.tar.gz.sha256"))
        assertFalse(BackupIntegrity.isArchive("com.app.tar.gz.enc.sha256"))
        assertFalse(BackupIntegrity.isArchive("com.app.tar.gz.enc.kdf"))
        assertFalse(BackupIntegrity.isArchive("enc"))
    }
}
