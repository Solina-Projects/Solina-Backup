package com.machiav3lli.backup.utils

import java.io.File
import java.io.IOException

/** All moves are between directories on the same volume. Keep the undo directory
 * on any failed rollback so a later run cannot erase the last copy. */
internal fun replaceStaged(
    target: File,
    staged: File,
    undo: File,
    current: List<String>,
    incoming: List<String>,
    move: (File, File) -> Unit,
) {
    require(incoming.isNotEmpty()) { "No restorable entries" }
    (current + incoming).forEach {
        require(it.isNotBlank() && it !in listOf(".", "..") &&
            File(it).name == it && !it.startsWith(".solina-restore-"))
    }
    val moved = mutableListOf<Pair<File, File>>()
    fun transfer(from: File, to: File, names: List<String>) {
        names.forEach {
            val src = File(from, it)
            val dst = File(to, it)
            move(src, dst)
            moved.add(src to dst)
        }
    }
    try {
        transfer(target, undo, current)
        transfer(staged, target, incoming)
    } catch (error: Exception) {
        try {
            moved.asReversed().forEach { (src, dst) -> move(dst, src) }
        } catch (rollback: Exception) {
            error.addSuppressed(rollback)
            throw IOException("Restore interrupted. Previous data retained in $undo", error)
        }
        throw error
    }
}
