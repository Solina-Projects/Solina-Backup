package com.machiav3lli.backup.ui.pages

import android.content.Context
import com.machiav3lli.backup.SolinaNative
import com.machiav3lli.backup.data.entity.StorageFile
import com.machiav3lli.backup.utils.BackupIntegrity
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

private const val PREFIX = "SolinaBackup-media-manifest-"
private const val MEDIA = "SolinaBackup-media"
internal fun StorageFile.writeVerified(name: String, data: ByteArray): StorageFile {
    check(findFile(name) == null)
    val file = createFile(name)
    try {
        checkNotNull(file.outputStream()).use { it.write(data) }
        check(BackupIntegrity.sha256Hex(file) == SolinaNative.sha256Bytes(data))
        return file
    } catch (e: Exception) {
        runCatching { file.delete() }
        throw e
    }
}

internal fun saveDocument(dir: StorageFile, name: String, bytes: ByteArray, count: Int): ExportResult {
    val key = exportPassword()?.let(::exportKey)
    val payload = key?.let { sealDocument(bytes, it) } ?: bytes
    val filename = if (key == null) name else "$name.enc"
    val hash = SolinaNative.sha256Bytes(payload)
    dir.writeVerified(filename, payload)
    dir.writeVerified("$filename.sha256", "$hash  $filename\n".toByteArray())
    return ExportResult(count, payload.size.toLong(), filename, hash, true)
}

private fun StorageFile.bytes() = checkNotNull(inputStream()).use { it.readBytes() }
private fun mediaDir() = checkNotNull(backupRootOrNull()?.findFile(MEDIA))
internal fun snapshots(): List<String> = mediaDir().listFiles(useCache = false)
    .mapNotNull { it.name }.filter { it.startsWith(PREFIX) && (it.endsWith(".json") || it.endsWith(".json.enc")) }
    .sortedDescending()

private fun readIndex(dir: StorageFile, name: String, key: ByteArray?): JsonArray {
    val bytes = checkNotNull(dir.findFile(safePart(name))).bytes()
    val data = if (name.endsWith(".enc")) openDocument(bytes, checkNotNull(key)) else bytes
    val index = Json.parseToJsonElement(data.decodeToString()).jsonObject
    require(index["app"]?.jsonPrimitive?.content == "Solina Backup")
    val rows = index.getValue("files").jsonArray
    require(rows.isNotEmpty() && (index["count"]?.jsonPrimitive?.int ?: rows.size) == rows.size)
    return rows
}

private fun JsonObject.field(key: String) = getValue(key).jsonPrimitive.content
private fun keyHex(key: ByteArray) = key.joinToString("") { "%02x".format(it) }

internal data class MediaPreview(val count: Int, val bytes: Long, val added: Int, val removed: Int, val examples: String)

internal fun previewSnapshot(name: String, previous: String?): MediaPreview {
    val dir = mediaDir()
    val key = exportPassword()?.let(::exportKey)
    val rows = readIndex(dir, name, key)
    fun JsonArray.identities() = map { it.jsonObject.field("sha256") }.toSet()
    val before = previous?.let { runCatching { readIndex(dir, it, key).identities() }.getOrNull() }
    val now = rows.identities()
    return MediaPreview(rows.size, rows.sumOf { it.jsonObject.getValue("size").jsonPrimitive.long },
        before?.let { (now - it).size } ?: -1, before?.let { (it - now).size } ?: -1, rows.take(3).joinToString("\n") { it.jsonObject.field("name") })
}

private fun verifyRows(dir: StorageFile, rows: JsonArray) {
    for (row in rows) {
        val item = row.jsonObject
        val file = checkNotNull(dir.findFile(safePart(item.field("path"))))
        val expected = item["storedHash"]?.jsonPrimitive?.content ?: item.field("sha256")
        check(BackupIntegrity.sha256Hex(file) == expected)
    }
}

fun verifyLatestMediaManifest(): Boolean = runCatching {
    val dir = mediaDir()
    verifyRows(dir, readIndex(dir, snapshots().first(), exportPassword()?.let(::exportKey)))
    true
}.getOrDefault(false)

private inline fun <T> withScratch(context: Context, block: (File, File) -> T): T {
    val folder = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "media-").toFile()
    return try { block(File(folder, "plain"), File(folder, "encrypted")) }
    finally { folder.deleteRecursively() }
}

@Synchronized
fun copyMediaToBackup(context: Context, onProgress: (Int, Int) -> Unit): Result<ExportResult> = runCatching {
    val root = checkNotNull(backupRootOrNull()) { "backup location not configured" }
    val items = listMediaItems(context)
    check(items.isNotEmpty()) { "No accessible media" }
    val dir = root.ensureDirectory(MEDIA)
    val key = exportPassword()?.let(::exportKey)
    val keyId = key?.let { SolinaNative.sha256Bytes(it).take(16) }
    val rows = mutableListOf<JsonObject>()
    var total = 0L
    var failures = 0
    items.forEachIndexed { index, item ->
        try {
            withScratch(context) { plain, encrypted ->
                val size = checkNotNull(context.contentResolver.openInputStream(item.contentUri)).use { input ->
                    plain.outputStream().use { input.copyTo(it) }
                }
                check(size > 0 && (item.size <= 0 || item.size == size))
                val hash = checkNotNull(SolinaNative.sha256File(plain.path))
                val path = if (key == null) "$hash.bin" else "$hash-$keyId.enc"
                val existing = dir.findFile(path)
                val storedHash = if (existing != null) {
                    if (key != null) {
                        checkNotNull(existing.inputStream()).use { input -> encrypted.outputStream().use { input.copyTo(it) } }
                        check(plain.delete())
                        check(SolinaNative.aesDecryptFile(encrypted.path, plain.path, keyHex(key)))
                        check(SolinaNative.sha256File(plain.path) == hash)
                        checkNotNull(SolinaNative.sha256File(encrypted.path))
                    } else hash
                } else {
                    val source = if (key == null) plain else {
                        check(SolinaNative.aesEncryptFile(plain.path, encrypted.path, keyHex(key)))
                        encrypted
                    }
                    val expected = checkNotNull(SolinaNative.sha256File(source.path))
                    val target = dir.createFile(path)
                    try {
                        checkNotNull(target.outputStream()).use { out -> source.inputStream().use { it.copyTo(out) } }
                        check(BackupIntegrity.sha256Hex(target) == expected)
                    } catch (error: Exception) {
                        runCatching { target.delete() }
                        throw error
                    }
                    expected
                }
                rows.add(buildJsonObject {
                    put("name", safePart(item.displayName))
                    put("album", item.album)
                    put("path", path)
                    put("size", size)
                    put("sha256", hash)
                    put("storedHash", storedHash)
                })
                total += size
            }
        } catch (_: Exception) {
            failures++
        }
        onProgress(index + 1, items.size)
    }
    check(failures == 0) { "$failures files failed to copy" }
    val index = buildJsonObject {
        put("app", "Solina Backup")
        put("count", items.size)
        put("files", JsonArray(rows))
    }.toString().toByteArray()
    val name = "$PREFIX${timestampFileSuffix()}-${UUID.randomUUID()}.json" + if (key == null) "" else ".enc"
    verifyRows(dir, JsonArray(rows))
    val saved = dir.writeVerified(name, key?.let { sealDocument(index, it) } ?: index)
    check(readIndex(dir, name, key) == JsonArray(rows))
    ExportResult(items.size, total, saved.name ?: name, verified = true)
}

internal fun restoreSnapshot(context: Context, name: String, destination: StorageFile): Int {
    val dir = mediaDir()
    val key = exportPassword()?.let(::exportKey)
    val rows = readIndex(dir, name, key)
    verifyRows(dir, rows)
    val out = destination.ensureDirectory("SolinaRestore-${UUID.randomUUID()}")
    for (row in rows) withScratch(context) { plain, encrypted ->
        val item = row.jsonObject
        val source = checkNotNull(dir.findFile(safePart(item.field("path"))))
        val privateCopy = name.endsWith(".enc")
        checkNotNull(source.inputStream()).use { input ->
            (if (privateCopy) encrypted else plain).outputStream().use { input.copyTo(it) }
        }
        if (privateCopy) check(SolinaNative.aesDecryptFile(encrypted.path, plain.path, keyHex(checkNotNull(key))))
        check(SolinaNative.sha256File(plain.path) == item.field("sha256"))
        val album = item["album"]?.jsonPrimitive?.content.orEmpty().split('/').filter { it.isNotBlank() }
            .fold(out) { folder, part -> folder.ensureDirectory(safePart(part)) }
        val filename = safePart(item.field("name"))
        val target = album.createFile(if (album.findFile(filename) == null) filename else "${UUID.randomUUID()}-$filename")
        checkNotNull(target.outputStream()).use { output -> plain.inputStream().use { it.copyTo(output) } }
        check(BackupIntegrity.sha256Hex(target) == item.field("sha256"))
    }
    return rows.size
}
