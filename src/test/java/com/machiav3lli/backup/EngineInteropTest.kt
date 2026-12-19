package com.machiav3lli.backup

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.File

@EnabledIfEnvironmentVariable(named = "SOLINA_HOST_LIBRARY", matches = ".+")
class EngineInteropTest {
    private fun call(method: String, vararg args: Any): Boolean {
        val signature = args.map { it.javaClass }.toTypedArray()
        val native = SolinaNative::class.java.getDeclaredMethod(method, *signature)
        native.isAccessible = true
        return native.invoke(null, *args) as Boolean
    }

    @Test fun bothDirections(@TempDir dir: File) {
        SolinaNative.engineName()
        System.load(checkNotNull(System.getenv("SOLINA_HOST_LIBRARY")))
        assertTrue(call("nativeAvailable"))
        val source = File(dir, "ب".repeat(60) + ".jpg")
        source.writeBytes(ByteArray(1_100_000) { (it * 31).toByte() })
        val key = "a5".repeat(32)
        val enc = File(dir, "data.enc")
        val plain = File(dir, "decoded")
        assertTrue(SolinaFallback.aesEncryptFile(source, enc, key))
        assertTrue(call("nativeAesDecryptFile", enc.path, plain.path, key))
        assertArrayEquals(source.readBytes(), plain.readBytes())
        assertTrue(call("nativeAesEncryptFile", source.path, enc.path, key))
        assertTrue(SolinaFallback.aesDecryptFile(enc, plain, key))
        assertArrayEquals(source.readBytes(), plain.readBytes())
        val tar = File(dir, "media.tar.gz")
        val out = File(dir, "rust")
        assertTrue(SolinaFallback.tarCreate(tar, listOf(source)))
        assertTrue(call("nativeTarExtract", tar.path, out.path))
        assertArrayEquals(source.readBytes(), File(out, source.name).readBytes())
        val other = File(dir, "kotlin")
        assertTrue(call("nativeTarCreate", tar.path, arrayOf(source.path)))
        assertTrue(SolinaFallback.tarExtract(tar, other))
        assertArrayEquals(source.readBytes(), File(other, source.name).readBytes())
    }
}
