/*
 * Solina Backup: backup integrity checksums (Rust-accelerated).
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.utils

import com.machiav3lli.backup.SolinaNative
import com.machiav3lli.backup.data.entity.StorageFile
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * Integrity helpers for app backups: SHA-256 sidecars (<archive>.sha256)
 * written next to freshly created archives. Hashing goes through the Rust
 * engine when the backup location is file-backed, and falls back to a
 * streaming JVM hash over SAF otherwise. Restores can later re-hash and
 * compare to detect corrupted backups.
 */
object BackupIntegrity {

    /** SHA-256 of a stored backup archive (Rust engine, JVM fallback). */
    fun sha256Hex(storageFile: StorageFile): String? {
        val path = storageFile.path
        if (path != null && File(path).isFile) {
            SolinaNative.sha256File(path)?.let { return it }
        }
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            storageFile.inputStream()?.use { raw ->
                DigestInputStream(raw, digest).use { input ->
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                    }
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    /** Archives created by the tar pipeline (compressed or not). */
    fun isArchive(name: String): Boolean =
        name.endsWith(".tar.gz") || name.endsWith(".tgz") || name.endsWith(".tar.zst") || name.endsWith(".tar")

    /**
     * Writes a ".sha256" sidecar for every archive in [backupDir] that does
     * not have one yet. Returns the number of sidecars written.
     */
    fun writeChecksumSidecars(backupDir: StorageFile): Int {
        var written = 0
        runCatching {
            backupDir.listFiles(useCache = false).forEach { archive ->
                val name = archive.name ?: return@forEach
                if (!isArchive(name)) return@forEach
                val sidecarName = "$name.sha256"
                if (backupDir.findFile(sidecarName) != null) return@forEach
                val hash = sha256Hex(archive) ?: return@forEach
                val sidecar = backupDir.createFile(sidecarName, "text/plain")
                    ?: return@forEach
                if (sidecar.writeText("$hash  $name\n")) written++
            }
        }
        return written
    }

    /** True when the archive still matches its recorded checksum. */
    fun verifyArchive(backupDir: StorageFile, archiveName: String): Boolean {
        val sidecar = backupDir.findFile("$archiveName.sha256") ?: return false
        val expected = runCatching { sidecar.readText() }.getOrNull()
            ?.trim()?.substringBefore(' ') ?: return false
        val archive = backupDir.findFile(archiveName) ?: return false
        val actual = sha256Hex(archive) ?: return false
        return actual.equals(expected, ignoreCase = true)
    }
}