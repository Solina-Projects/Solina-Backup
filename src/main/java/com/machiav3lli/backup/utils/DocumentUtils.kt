package com.machiav3lli.backup.utils

import com.machiav3lli.backup.data.entity.StorageFile
import com.machiav3lli.backup.manager.handler.ShellHandler.Companion.quote
import com.machiav3lli.backup.manager.handler.ShellHandler.Companion.runAsRootPipeInCollectErr
import com.machiav3lli.backup.manager.handler.ShellHandler.Companion.runAsRootPipeOutCollectErr
import java.io.File
import java.io.IOException
import java.security.DigestOutputStream
import java.security.MessageDigest

internal fun Pair<Int, String>.requireCopySuccess() {
    if (first != 0) throw IOException("Copy failed ($first): ${second.take(256)}")
}

fun copyDocumentToRootFile(sourceFile: StorageFile, targetPath: String) {
    sourceFile.inputStream()?.use { input ->
        runAsRootPipeInCollectErr(input, "cat >${quote(targetPath)}").requireCopySuccess()
    } ?: throw IOException("Cannot read ${sourceFile.path}")
}

fun copyRootFileToDocument(sourcePath: String, targetDir: StorageFile, name: String) {
    val source = File(sourcePath)
    val digest = MessageDigest.getInstance("SHA-256")
    val target = targetDir.createFile(name)
    try {
        target.outputStream()?.use { stream ->
            val output = DigestOutputStream(stream, digest)
            if (source.isFile && source.canRead()) {
                source.inputStream().use { input ->
                    if (input.copyTo(output) != source.length()) throw IOException("Incomplete copy")
                }
            } else {
                runAsRootPipeOutCollectErr(output, "cat ${quote(sourcePath)}").requireCopySuccess()
            }
        } ?: throw IOException("Cannot write ${target.path}")
        val hash = digest.digest().joinToString("") { "%02x".format(it) }
        if (BackupIntegrity.sha256Hex(target) != hash) throw IOException("Copy verification failed")
    } catch (e: Exception) {
        runCatching { target.delete() }
        throw e
    }
}
