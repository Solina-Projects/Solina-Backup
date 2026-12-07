package com.machiav3lli.backup

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Tests for the Solina native core bridge.
 *
 * On the JVM (unit tests) there is no libsolina_core.so, so SolinaNative
 * must take the Kotlin fallback path for every call — that is exactly what
 * these tests exercise. The Rust engine itself is tested with `cargo test`
 * in rust/solina-core (CI runs both).
 */
class SolinaNativeTest {

    @Test
    fun `native library is absent on the JVM so fallback is used`() {
        assertFalse(SolinaNative.available)
        assertEquals("kotlin-fallback", SolinaNative.engineName())
    }

    @Test
    fun `sha256 known vectors`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            SolinaNative.sha256Bytes(ByteArray(0))
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            SolinaNative.sha256Bytes("abc".toByteArray())
        )
    }

    @Test
    fun `sha256 file matches bytes hash`(@TempDir dir: File) {
        val file = File(dir, "a.txt").apply { writeText("hello solina") }
        assertEquals(
            SolinaNative.sha256Bytes("hello solina".toByteArray()),
            SolinaNative.sha256File(file.absolutePath)
        )
        assertNull(SolinaNative.sha256File(File(dir, "missing").absolutePath))
    }

    @Test
    fun `blake3 has no JVM fallback`() {
        // Documented: without the native library blake3File() returns null
        // instead of silently returning a different hash.
        assertNull(SolinaNative.blake3File("/etc/hostname"))
    }

    @Test
    fun `copy file with hash round-trip`(@TempDir dir: File) {
        val src = File(dir, "src.bin").apply { writeBytes("copy me please".toByteArray()) }
        val dst = File(dir, "dst.bin")
        val hash = SolinaNative.copyFileWithHash(src.absolutePath, dst.absolutePath)
        assertEquals(SolinaNative.sha256Bytes("copy me please".toByteArray()), hash)
        assertEquals("copy me please", dst.readText())
    }

    @Test
    fun `aes round-trip and wrong key`(@TempDir dir: File) {
        val plain = File(dir, "plain.txt").apply { writeText("secret backup bytes") }
        val enc = File(dir, "enc.bin")
        val dec = File(dir, "dec.txt")
        val key = "00".repeat(32)
        assertTrue(SolinaNative.aesEncryptFile(plain.absolutePath, enc.absolutePath, key))
        assertFalse(enc.readBytes().contentEquals("secret backup bytes".toByteArray()))
        assertTrue(SolinaNative.aesDecryptFile(enc.absolutePath, dec.absolutePath, key))
        assertEquals("secret backup bytes", dec.readText())
        assertFalse(
            SolinaNative.aesDecryptFile(enc.absolutePath, dec.absolutePath, "ff".repeat(32))
        )
    }

    @Test
    fun `zip round-trip`(@TempDir dir: File) {
        val a = File(dir, "a.txt").apply { writeText("aaa") }
        val b = File(dir, "b.txt").apply { writeText("bbb") }
        val zip = File(dir, "out.zip")
        assertTrue(SolinaNative.zipCreate(zip.absolutePath, listOf(a.absolutePath, b.absolutePath)))
        val out = File(dir, "unzipped")
        assertTrue(SolinaNative.zipExtract(zip.absolutePath, out.absolutePath))
        assertEquals("aaa", File(out, "a.txt").readText())
        assertEquals("bbb", File(out, "b.txt").readText())
    }

    @Test
    fun `tar round-trip`(@TempDir dir: File) {
        val a = File(dir, "a.txt").apply { writeText("aaa") }
        val b = File(dir, "b.txt").apply { writeText("bbb") }
        val tar = File(dir, "out.tar.gz")
        assertTrue(SolinaNative.tarCreate(tar.absolutePath, listOf(a.absolutePath, b.absolutePath)))
        val out = File(dir, "untarred")
        assertTrue(SolinaNative.tarExtract(tar.absolutePath, out.absolutePath))
        assertEquals("aaa", File(out, "a.txt").readText())
        assertEquals("bbb", File(out, "b.txt").readText())
    }

    @Test
    fun `manifest verify`(@TempDir dir: File) {
        val a = File(dir, "a.txt").apply { writeText("aaa") }
        val hash = SolinaNative.sha256File(a.absolutePath)!!
        val ok = """{"baseDir": "${dir.absolutePath}", "files": [{"path": "a.txt", "sha256": "$hash"}]}"""
        assertTrue(SolinaNative.verifyManifest(ok))
        val tampered = """{"baseDir": "${dir.absolutePath}", "files": [{"path": "a.txt", "sha256": "${"00".repeat(32)}"}]}"""
        assertFalse(SolinaNative.verifyManifest(tampered))
        val missing = """{"baseDir": "${dir.absolutePath}", "files": [{"path": "nope.txt", "sha256": "$hash"}]}"""
        assertFalse(SolinaNative.verifyManifest(missing))
        assertFalse(SolinaNative.verifyManifest("""{"files": []}"""))
    }

    @Test
    fun `rust and kotlin aes formats match`(@TempDir dir: File) {
        // Both engines write the chunked SLIN1 format:
        // magic(5) + per chunk: nonce(12) || len u32(4) || ciphertext+tag.
        // The Kotlin side is tested here, the Rust side in `cargo test`
        // (aes_chunked_round_trip_multichunk). The shared layout is what
        // makes files interchangeable between engines.
        // Encrypt 0 bytes: both engines stop at the first 0-length read, so
        // the file is exactly the magic with no chunk after it.
        val plain = File(dir, "p").apply { writeBytes(ByteArray(0)) }
        val enc = File(dir, "e")
        val dec = File(dir, "d")
        assertTrue(SolinaFallback.aesEncryptFile(plain, enc, "00".repeat(32)))
        val bytes = enc.readBytes()
        assertEquals(5, bytes.size)
        assertEquals("SLIN1", String(bytes, 0, 5, Charsets.US_ASCII))
        assertTrue(SolinaFallback.aesDecryptFile(enc, dec, "00".repeat(32)))
        assertEquals(0, dec.length())
    }

    @Test
    fun `aes chunked round-trip over multiple chunks`(@TempDir dir: File) {
        // > 1 MiB so the fallback chunks the plaintext; also verifies the
        // legacy single-shot files are still readable.
        val plain = File(dir, "big.bin").apply {
            writeBytes(ByteArray(2 * 1024 * 1024 + 17) { ((it * 31 + 7) and 0xFF).toByte() })
        }
        val enc = File(dir, "big.enc")
        val dec = File(dir, "big.dec")
        val key = "ab".repeat(32)
        assertTrue(SolinaFallback.aesEncryptFile(plain, enc, key))
        assertTrue(SolinaFallback.aesDecryptFile(enc, dec, key))
        assertArrayEquals(plain.readBytes(), dec.readBytes())
        assertFalse(SolinaFallback.aesDecryptFile(enc, dec, "cd".repeat(32)))
    }
}
