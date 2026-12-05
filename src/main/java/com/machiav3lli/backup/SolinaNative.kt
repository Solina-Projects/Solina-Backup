/*
 * Solina Backup: native core bridge.
 *
 * Kotlin side of rust/solina-core (crate `solina_core`, JNI symbols
 * Java_com_machiav3lli_backup_SolinaNative_* in rust/solina-core/src/lib.rs).
 *
 * Every public function here tries the Rust engine first and falls back to
 * the pure-JVM implementation in SolinaFallback when the native library is
 * missing, fails to load, or a native call returns null/false. A missing
 * libsolina_core.so can therefore never crash the app or break a backup.
 *
 * NOTE: BLAKE3 has no JVM fallback (no blake3 in the JDK) — blake3File()
 * returns null without the native library, and callers must use sha256File().
 */
package com.machiav3lli.backup

import android.util.Log
import java.io.File

object SolinaNative {
    private const val TAG = "SolinaNative"

    /** True when libsolina_core.so loaded successfully. */
    val available: Boolean

    init {
        var loaded = false
        try {
            System.loadLibrary("solina_core")
            // nativeAvailable() itself proves the JNI symbols resolve.
            loaded = runCatching { nativeAvailable() }.getOrDefault(false)
        } catch (e: Throwable) {
            Log.w(TAG, "Rust core unavailable, using Kotlin fallback: ${e.message}")
        }
        available = loaded
    }

    /** True when the Rust engine answered (native lib loaded + JNI linked). */
    fun engineName(): String = if (available) "rust" else "kotlin-fallback"

    //---------------------------------------------------------------------------------- JNI

    @JvmStatic
    private external fun nativeAvailable(): Boolean

    @JvmStatic
    private external fun nativeSha256File(path: String): String?

    @JvmStatic
    private external fun nativeBlake3File(path: String): String?

    @JvmStatic
    private external fun nativeSha256Bytes(data: ByteArray): String?

    @JvmStatic
    private external fun nativeAesEncryptFile(input: String, output: String, keyHex: String): Boolean

    @JvmStatic
    private external fun nativeAesDecryptFile(input: String, output: String, keyHex: String): Boolean

    @JvmStatic
    private external fun nativeZipCreate(zipPath: String, files: Array<String>): Boolean

    @JvmStatic
    private external fun nativeZipExtract(zipPath: String, destDir: String): Boolean

    @JvmStatic
    private external fun nativeTarCreate(tarPath: String, files: Array<String>): Boolean

    @JvmStatic
    private external fun nativeTarExtract(tarPath: String, destDir: String): Boolean

    @JvmStatic
    private external fun nativeCopyFileWithHash(src: String, dst: String): String?

    @JvmStatic
    private external fun nativeVerifyManifest(manifestJson: String): Boolean

    //-------------------------------------------------------------------------------- wrappers

    /** SHA-256 of a file, lowercase hex, or null on error. */
    fun sha256File(path: String): String? {
        if (available) {
            runCatching { nativeSha256File(path) }.getOrNull()?.let { return it }
        }
        return SolinaFallback.sha256File(File(path))
    }

    /** BLAKE3 of a file, lowercase hex, or null (no JVM fallback exists). */
    fun blake3File(path: String): String? {
        if (!available) return null
        return runCatching { nativeBlake3File(path) }.getOrNull()
    }

    /** SHA-256 of a byte array, lowercase hex. */
    fun sha256Bytes(data: ByteArray): String {
        if (available) {
            runCatching { nativeSha256Bytes(data) }.getOrNull()?.let { return it }
        }
        return SolinaFallback.sha256Bytes(data)
    }

    /**
     * AES-256-GCM encrypt a file. `keyHex` is 64 hex chars (32 bytes).
     * Output layout is identical in Rust and Kotlin: nonce(12) || ciphertext+tag.
     */
    fun aesEncryptFile(input: String, output: String, keyHex: String): Boolean {
        if (available && runCatching { nativeAesEncryptFile(input, output, keyHex) }.getOrDefault(false)) {
            return true
        }
        return SolinaFallback.aesEncryptFile(File(input), File(output), keyHex)
    }

    /** AES-256-GCM decrypt a file written by [aesEncryptFile]. */
    fun aesDecryptFile(input: String, output: String, keyHex: String): Boolean {
        if (available && runCatching { nativeAesDecryptFile(input, output, keyHex) }.getOrDefault(false)) {
            return true
        }
        return SolinaFallback.aesDecryptFile(File(input), File(output), keyHex)
    }

    /** Create a ZIP (deflate) archive holding `files` (stored by file name). */
    fun zipCreate(zipPath: String, files: List<String>): Boolean {
        if (available && runCatching { nativeZipCreate(zipPath, files.toTypedArray()) }.getOrDefault(false)) {
            return true
        }
        return SolinaFallback.zipCreate(File(zipPath), files.map(::File))
    }

    /** Extract a ZIP archive into `destDir`. */
    fun zipExtract(zipPath: String, destDir: String): Boolean {
        if (available && runCatching { nativeZipExtract(zipPath, destDir) }.getOrDefault(false)) {
            return true
        }
        return SolinaFallback.zipExtract(File(zipPath), File(destDir))
    }

    /** Create a TAR.GZ archive holding `files` (stored by file name). */
    fun tarCreate(tarPath: String, files: List<String>): Boolean {
        if (available && runCatching { nativeTarCreate(tarPath, files.toTypedArray()) }.getOrDefault(false)) {
            return true
        }
        return SolinaFallback.tarCreate(File(tarPath), files.map(::File))
    }

    /** Extract a TAR.GZ archive into `destDir`. */
    fun tarExtract(tarPath: String, destDir: String): Boolean {
        if (available && runCatching { nativeTarExtract(tarPath, destDir) }.getOrDefault(false)) {
            return true
        }
        return SolinaFallback.tarExtract(File(tarPath), File(destDir))
    }

    /** Copy a file and return the SHA-256 of the copied bytes, or null on error. */
    fun copyFileWithHash(src: String, dst: String): String? {
        if (available) {
            runCatching { nativeCopyFileWithHash(src, dst) }.getOrNull()?.let { return it }
        }
        return SolinaFallback.copyFileWithHash(File(src), File(dst))
    }

    /**
     * Verify a backup manifest (JSON):
     * `{"baseDir": "/optional/prefix", "files": [{"path": "...", "sha256": "..."}]}`.
     * False when any file is missing or its hash mismatches.
     */
    fun verifyManifest(manifestJson: String): Boolean {
        if (available && runCatching { nativeVerifyManifest(manifestJson) }.getOrDefault(false)) {
            return true
        }
        return SolinaFallback.verifyManifest(manifestJson)
    }
}
