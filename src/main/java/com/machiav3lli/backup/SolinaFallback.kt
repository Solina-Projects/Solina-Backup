/*
 * Solina Backup: pure-JVM fallback for the Rust core (SolinaNative).
 *
 * Every function here mirrors a Rust function in rust/solina-core/src/lib.rs
 * with byte-identical formats, so a backup written by the fallback can be
 * read by the Rust engine and vice versa:
 *  - AES-GCM files: nonce(12) || ciphertext || tag(16), key = 32 bytes hex.
 *  - ZIP: deflate, entries stored by file name only.
 *  - TAR: ustar, gzip-compressed (.tar.gz), entries stored by file name only.
 *  - Manifest JSON: {"baseDir": "...", "files": [{"path", "sha256"}]}.
 *
 * BLAKE3 has no fallback (the JDK has no BLAKE3) — see SolinaNative.
 */
package com.machiav3lli.backup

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

    private const val NONCE_LEN = 12
    private const val TAG_BITS = 128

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
                if (din.read(nonce) != NONCE_LEN) break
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
    // Minimal ustar writer/reader (regular files only, names < 100 chars).
    // Format matches the Rust `tar` crate output closely enough that archives
    // round-trip between the two engines (verified by unit tests on each side).

    private const val BLOCK = 512

    private fun octalField(value: Long, width: Int): ByteArray {
        val octal = value.toString(8)
        val padded = octal.padStart(width - 1, '0')
        return (padded + "\u0000").toByteArray(Charsets.US_ASCII)
    }

    private fun tarHeader(name: String, size: Long, mtime: Long): ByteArray {
        val header = ByteArray(BLOCK)
        fun put(offset: Int, bytes: ByteArray) {
            bytes.copyInto(header, offset, 0, minOf(bytes.size, BLOCK - offset))
        }
        put(0, name.toByteArray(Charsets.US_ASCII))
        put(100, octalField(420, 8)) // mode 0644 (Kotlin has no octal literals)
        put(108, octalField(0, 8)) // uid
        put(116, octalField(0, 8)) // gid
        put(124, octalField(size, 12))
        put(136, octalField(mtime, 12))
        put(148, "        ".toByteArray(Charsets.US_ASCII)) // checksum field = spaces
        put(156, byteArrayOf('0'.code.toByte())) // regular file
        put(257, "ustar\u0000".toByteArray(Charsets.US_ASCII))
        put(263, "00".toByteArray(Charsets.US_ASCII))
        var sum = 0
        for (b in header) sum += b.toInt() and 0xFF
        val checksum = "%06o\u0000 ".format(sum).toByteArray(Charsets.US_ASCII)
        checksum.copyInto(header, 148)
        return header
    }

    fun tarCreate(tarFile: File, files: List<File>): Boolean = runCatching {
        GZIPOutputStream(FileOutputStream(tarFile)).use { gzip ->
            for (file in files) {
                require(file.name.toByteArray(Charsets.US_ASCII).size <= 100) {
                    "tar entry name too long: ${file.name}"
                }
                gzip.write(tarHeader(file.name, file.length(), file.lastModified() / 1000))
                FileInputStream(file).use { input ->
                    val buf = ByteArray(128 * 1024)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) gzip.write(buf, 0, n)
                }
                val padding = (BLOCK - (file.length() % BLOCK)) % BLOCK
                if (padding > 0) gzip.write(ByteArray(padding.toInt()))
            }
            gzip.write(ByteArray(BLOCK * 2)) // end-of-archive zero blocks
        }
        true
    }.getOrDefault(false)

    private fun parseOctal(bytes: ByteArray, offset: Int, length: Int): Long {
        val text = bytes.copyOfRange(offset, offset + length)
            .toString(Charsets.US_ASCII).trim { it == '\u0000' || it == ' ' }
        return if (text.isEmpty()) 0 else text.toLong(8)
    }

    fun tarExtract(tarFile: File, destDir: File): Boolean = runCatching {
        destDir.mkdirs()
        GZIPInputStream(FileInputStream(tarFile)).use { gzip ->
            val header = ByteArray(BLOCK)
            while (true) {
                var read = 0
                while (read < BLOCK) {
                    val n = gzip.read(header, read, BLOCK - read)
                    if (n == -1) return@runCatching true
                    read += n
                }
                if (header.all { it == 0.toByte() }) return@runCatching true
                val name = header.copyOfRange(0, 100)
                    .toString(Charsets.US_ASCII).trimEnd('\u0000')
                val size = parseOctal(header, 124, 12)
                val type = header[156].toInt().toChar()
                if (type == '0' || type == '\u0000') {
                    require(!name.startsWith("/") && !name.contains("..")) {
                        "unsafe tar entry: $name"
                    }
                    val target = File(destDir, name)
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { out ->
                        var remaining = size
                        val buf = ByteArray(128 * 1024)
                        while (remaining > 0) {
                            val want = minOf(buf.size.toLong(), remaining).toInt()
                            val n = gzip.read(buf, 0, want)
                            if (n == -1) error("truncated tar entry: $name")
                            out.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                }
                // skip the rest of the entry: for regular files the `size`
                // data bytes were already consumed, so only the padding to
                // the next 512-byte block remains; other entry types are
                // skipped whole (data + padding).
                val dataBlocks = ((size + BLOCK - 1) / BLOCK) * BLOCK
                var toSkip = if (type == '0' || type == '\u0000') dataBlocks - size else dataBlocks
                val skipBuf = ByteArray(8192)
                while (toSkip > 0) {
                    val n = gzip.read(skipBuf, 0, minOf(skipBuf.size.toLong(), toSkip).toInt())
                    if (n == -1) break
                    toSkip -= n
                }
            }
        }
        true
    }.getOrDefault(false)

    //---------------------------------------------------------------------------------- manifest

    // Minimal manifest parsing (no org.json: it is stubbed in JVM unit tests).
    // The manifest is written by copyMediaToBackup / the Rust engine, so the
    // shape is fixed: {"baseDir": "...", "files": [{"path", "sha256"}, ...]}.
    private val PATH_RE = Regex("\"path\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val SHA_RE = Regex("\"sha256\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val BASE_RE = Regex("\"baseDir\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    private fun unescapeJson(value: String): String =
        value.replace("\\\"", "\"").replace("\\\\", "\\")
            .replace("\\n", "\n").replace("\\r", "\r")

    fun verifyManifest(manifestJson: String): Boolean = runCatching {
        val baseDir = BASE_RE.find(manifestJson)?.groupValues?.get(1)?.let(::unescapeJson)
        val paths = PATH_RE.findAll(manifestJson).map { unescapeJson(it.groupValues[1]) }.toList()
        val hashes = SHA_RE.findAll(manifestJson).map { unescapeJson(it.groupValues[1]) }.toList()
        if (paths.isEmpty() || paths.size != hashes.size) return@runCatching false
        for ((path, expected) in paths.zip(hashes)) {
            val file = File(path).let { f ->
                if (f.isAbsolute) f
                else if (baseDir != null) File(baseDir, path)
                else f
            }
            if (!file.isFile) return@runCatching false
            if (sha256File(file)?.equals(expected, ignoreCase = true) != true) {
                return@runCatching false
            }
        }
        true
    }.getOrDefault(false)
}
