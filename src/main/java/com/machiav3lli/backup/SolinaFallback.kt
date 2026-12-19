/*
 * Solina Backup: pure-JVM fallback for the Rust core (SolinaNative).
 *
 * Every function here mirrors a Rust function in rust/solina-core/src/lib.rs
 * with byte-identical formats, so a backup written by the fallback can be
 * read by the Rust engine and vice versa:
 *  - AES-GCM files: nonce(12) || ciphertext || tag(16), key = 32 bytes hex.
 *  - ZIP: deflate, entries stored by file name only.
 *  - TAR: POSIX/PAX, gzip-compressed (.tar.gz), entries stored by file name only.
 *  - Manifest JSON: {"baseDir": "...", "files": [{"path", "sha256"}]}.
 *
 * BLAKE3 has no fallback (the JDK has no BLAKE3) — see SolinaNative.
 */
package com.machiav3lli.backup

import kotlinx.serialization.json.*
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object SolinaFallback {

    private fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun unhex(hexString: String): ByteArray {
        require(hexString.length % 2 == 0) { "odd-length hex" }
        return ByteArray(hexString.length / 2) { i ->
            hexString.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun sha256Stream(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(128 * 1024)
        var n: Int
        while (input.read(buf).also { n = it } != -1) {
            digest.update(buf, 0, n)
        }
        return hex(digest.digest())
    }

    fun sha256Bytes(data: ByteArray): String =
        hex(MessageDigest.getInstance("SHA-256").digest(data))

    fun sha256File(file: File): String? = runCatching {
        FileInputStream(file).use { sha256Stream(it) }
    }.getOrNull()

    fun copyFileWithHash(src: File, dst: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { output ->
                val buf = ByteArray(128 * 1024)
                var n: Int
                while (input.read(buf).also { n = it } != -1) {
                    digest.update(buf, 0, n)
                    output.write(buf, 0, n)
                }
            }
        }
        hex(digest.digest())
    }.getOrNull()

    //----------------------------------------------------------------------------------- AES-GCM

    private const val NONCE_LEN = 12
    private const val TAG_BITS = 128

    //----------------------------------------------------------------------------------- AES-GCM

    // Chunked format (must stay byte-identical with the Rust engine):
    // magic "SLIN1" || per chunk: nonce(12) || len u32 BE || ct+tag.
    // Nonces are base_nonce XOR counter_be64; legacy single-shot files
    // (nonce || ct+tag, no magic) are still decrypted.
    private const val CHUNK_MAGIC = "SLIN1"
    private const val CHUNK_SIZE = 1024 * 1024

    private fun chunkNonce(base: ByteArray, counter: Long): ByteArray {
        val out = base.copyOf()
        for (i in 0 until 8) {
            out[4 + i] = (out[4 + i].toInt() xor ((counter ushr ((7 - i) * 8)).toInt() and 0xFF)).toByte()
        }
        return out
    }

    fun aesEncryptFile(input: File, output: File, keyHex: String): Boolean = runCatching {
        val key = SecretKeySpec(unhex(keyHex), "AES")
        val baseNonce = ByteArray(NONCE_LEN).also { SecureRandom().nextBytes(it) }
        DataOutputStream(BufferedOutputStream(FileOutputStream(output))).use { out ->
            out.write(CHUNK_MAGIC.toByteArray(Charsets.US_ASCII))
            FileInputStream(input).use { fin ->
                var counter = 0L
                val buf = ByteArray(CHUNK_SIZE)
                while (true) {
                    val n = fin.read(buf)
                    if (n <= 0) break
                    val nonce = chunkNonce(baseNonce, counter)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
                    val ct = cipher.doFinal(buf, 0, n)
                    out.write(nonce)
                    out.writeInt(ct.size)
                    out.write(ct)
                    counter++
                }
            }
        }
        true
    }.getOrDefault(false)

    fun aesDecryptFile(input: File, output: File, keyHex: String): Boolean = runCatching {
        val temp = File.createTempFile("solina-", ".tmp", output.absoluteFile.parentFile)
        try {
            check(decryptToTemp(input, temp, keyHex))
            java.nio.file.Files.move(temp.toPath(), output.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            true
        } finally {
            temp.delete()
        }
    }.getOrDefault(false)

    private fun decryptToTemp(input: File, output: File, keyHex: String): Boolean = runCatching {
        val key = SecretKeySpec(unhex(keyHex), "AES")
        DataInputStream(BufferedInputStream(FileInputStream(input))).use { din ->
            val head = ByteArray(5)
            var headLen = 0
            while (headLen < 5) {
                val n = din.read(head, headLen, 5 - headLen)
                if (n <= 0) break
                headLen += n
            }
            val isChunked = headLen >= 5 && String(head, 0, 5, Charsets.US_ASCII) == CHUNK_MAGIC
            if (!isChunked) {
                // Legacy single-shot: nonce(12) || ciphertext+tag.
                val raw = head.copyOfRange(0, headLen) + din.readBytes()
                require(raw.size > NONCE_LEN + 16) { "file too short" }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, raw, 0, NONCE_LEN))
                output.writeBytes(cipher.doFinal(raw, NONCE_LEN, raw.size - NONCE_LEN))
                return@runCatching true
            }
            // Chunked stream.
            while (true) {
                val nonce = ByteArray(NONCE_LEN)
                val first = din.read()
                if (first < 0) break
                nonce[0] = first.toByte()
                din.readFully(nonce, 1, NONCE_LEN - 1)
                val len = din.readInt()
                require(len in 16..CHUNK_SIZE + 16) { "chunk length out of range" }
                val ct = ByteArray(len)
                din.readFully(ct)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
                output.appendBytes(cipher.doFinal(ct))
            }
            true
        }
    }.getOrDefault(false)

    //--------------------------------------------------------------------------------------- ZIP

    fun zipCreate(zipFile: File, files: List<File>): Boolean = runCatching {
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            for (file in files) {
                zip.putNextEntry(ZipEntry(file.name))
                FileInputStream(file).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        true
    }.getOrDefault(false)

    fun zipExtract(zipFile: File, destDir: File): Boolean = runCatching {
        destDir.mkdirs()
        ZipInputStream(FileInputStream(zipFile)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                require(!name.startsWith("/") && !name.contains("..")) { "unsafe zip entry: $name" }
                val target = File(destDir, name)
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { zip.copyTo(it) }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        true
    }.getOrDefault(false)

    //--------------------------------------------------------------------------------------- TAR
    fun tarCreate(tarFile: File, files: List<File>): Boolean = runCatching {
        require(files.isNotEmpty() && files.distinctBy { it.name }.size == files.size)
        TarArchiveOutputStream(GZIPOutputStream(tarFile.outputStream()), "UTF-8").use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            tar.setAddPaxHeadersForNonAsciiNames(true)
            files.forEach { file ->
                require(file.isFile)
                tar.putArchiveEntry(TarArchiveEntry(file, file.name))
                file.inputStream().use { it.copyTo(tar) }
                tar.closeArchiveEntry()
            }
            tar.finish()
        }
        true
    }.getOrDefault(false)

    fun tarExtract(tarFile: File, destDir: File): Boolean = runCatching {
        destDir.mkdirs()
        var count = 0
        GZIPInputStream(tarFile.inputStream()).use { gzip ->
            TarArchiveInputStream(gzip, "UTF-8").use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    require(entry.isCheckSumOK && entry.isFile && !entry.isLink && !entry.isSymbolicLink)
                    val target = File(destDir, entry.name)
                    require(entry.name == target.name && target.canonicalFile.parentFile == destDir.canonicalFile)
                    require(target.createNewFile())
                    try {
                        target.outputStream().use { require(tar.copyTo(it) == entry.size) }
                    } catch (e: Exception) {
                        target.delete()
                        throw e
                    }
                    count++
                }
                while (gzip.read() != -1) { /* verify gzip trailer */ }
            }
        }
        count > 0
    }.getOrDefault(false)

    fun verifyManifest(manifestJson: String): Boolean = runCatching {
        val root = Json.parseToJsonElement(manifestJson).jsonObject
        val base = root["baseDir"]?.jsonPrimitive?.content?.let { File(it).canonicalFile }
        val files = root.getValue("files").jsonArray
        files.isNotEmpty() && files.all { element ->
            val item = element.jsonObject
            val path = item.getValue("path").jsonPrimitive.also { require(it.isString) }.content
            val expected = item.getValue("sha256").jsonPrimitive.also { require(it.isString) }.content
            val file = (if (File(path).isAbsolute) File(path) else File(base, path)).canonicalFile
            (base == null || file.toPath().startsWith(base.toPath())) && file.isFile &&
                (item["size"] == null || item.getValue("size").jsonPrimitive.long == file.length()) &&
                sha256File(file)?.equals(expected, ignoreCase = true) == true
        }
    }.getOrDefault(false)
}
