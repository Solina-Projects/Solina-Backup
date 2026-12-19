package com.machiav3lli.backup

import com.machiav3lli.backup.utils.*
import com.machiav3lli.backup.ui.pages.*
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class RecoveryTest {
    @Test fun persianLongName(@TempDir dir: File) {
        val src = File(dir, "ب".repeat(60) + ".jpg").apply { writeText("sample") }
        val tar = File(dir, "test.gz")
        val out = File(dir, "out")
        assertTrue(SolinaFallback.tarCreate(tar, listOf(src)))
        assertTrue(SolinaFallback.tarExtract(tar, out))
        assertEquals("sample", File(out, src.name).readText())
    }

    @Test fun incompleteHeader(@TempDir dir: File) {
        val tar = File(dir, "test.gz")
        GZIPOutputStream(tar.outputStream()).use { it.write(ByteArray(48) { 65 }) }
        assertFalse(SolinaFallback.tarExtract(tar, File(dir, "out")))
    }

    @Test fun malformedJson(@TempDir dir: File) {
        val f = File(dir, "photo").apply { writeText("abc") }
        val json = """{"files":[{"path":"$f","sha256":"${SolinaFallback.sha256File(f)}"}]}"""
        assertTrue(SolinaNative.verifyManifest(json))
        assertFalse(SolinaNative.verifyManifest(json.dropLast(1)))
    }

    @Test fun independentArchiveHeaders() {
        val headers = mutableSetOf<String>()
        val secret = generateKeyFromPassword("test", FALLBACK_SALT)
        repeat(5) {
            val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
            val header = archiveHeader(nonce)
            assertTrue(headers.add(header))
            val bytes = ByteArrayOutputStream()
            bytes.write(header.toByteArray())
            bytes.encryptStream(secret, nonce).use { it.write("content".toByteArray()) }
            val parsed = bytes.toByteArray().inputStream().readEncryptedHeader()
            assertEquals(CURRENT_KDF_ITERATIONS, parsed.iterations)
            assertArrayEquals(nonce, parsed.archiveIv)
            assertEquals("content", parsed.stream.decryptStream(secret, parsed.archiveIv).reader().readText())
        }
    }

    @Test fun rollbackIncludesHiddenFiles(@TempDir dir: File) {
        val staged = File(dir, "stage").apply { mkdir() }
        val undo = File(dir, "undo").apply { mkdir() }
        val hidden = File(dir, ".data").apply { writeText("old") }
        File(staged, ".data").writeText("new")
        assertThrows(java.io.IOException::class.java) {
            replaceStaged(dir, staged, undo, listOf(".data"), listOf(".data", "missing")) { a, b ->
                java.nio.file.Files.move(a.toPath(), b.toPath())
            }
        }
        assertEquals("old", hidden.readText())
        assertEquals("new", File(staged, ".data").readText())
    }
    @Test fun privateIndexRejectsChangesAndWrongPassword() {
        val key = ByteArray(32) { it.toByte() }
        val payload = "آلبوم نوروز".toByteArray()
        val sealed = sealDocument(payload, key)
        assertArrayEquals(payload, openDocument(sealed, key))
        assertThrows(Exception::class.java) { openDocument(sealed, ByteArray(32)) }
        assertThrows(Exception::class.java) { openDocument(sealed.copyOf(sealed.size - 1), key) }
    }

    @Test fun safeAlbumNames() {
        assertEquals("سفر", safePart("سفر"))
        listOf("", ".", "..", "a/b", "/path").forEach { name ->
            assertThrows(IllegalArgumentException::class.java) { safePart(name) }
        }
    }

    @Test fun incompleteChunkKeepsExistingOutput(@TempDir dir: File) {
        val dst = File(dir, "restored").apply { writeText("old") }
        val enc = File(dir, "partial").apply { writeText("SLIN1abc") }
        assertFalse(SolinaFallback.aesDecryptFile(enc, dst, "01".repeat(32)))
        assertEquals("old", dst.readText())
    }
}
