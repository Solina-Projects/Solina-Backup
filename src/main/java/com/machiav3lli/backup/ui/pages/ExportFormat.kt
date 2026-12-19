package com.machiav3lli.backup.ui.pages

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private val magic = "SLMETA1".toByteArray()

// Small exports and indexes authenticate the entire document, including its end.
internal fun sealDocument(bytes: ByteArray, key: ByteArray): ByteArray {
    val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
    return magic + nonce + cipher.doFinal(bytes)
}

internal fun openDocument(bytes: ByteArray, key: ByteArray): ByteArray {
    require(bytes.size >= 35 && bytes.copyOfRange(0, 7).contentEquals(magic))
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, bytes, 7, 12))
    return cipher.doFinal(bytes, 19, bytes.size - 19)
}

internal fun safePart(name: String): String {
    require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name && '\u0000' !in name)
    return name
}
