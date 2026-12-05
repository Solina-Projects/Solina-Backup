/*
 * Solina Backup: Android Keystore key wrapping.
 * Based on Neo Backup (AGPL-3.0).
 */
package com.machiav3lli.backup.utils

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Wraps a portable 32-byte master key with a non-exportable Keystore key.
 * - The master key is still derived from the user password, so it can be
 *   re-created on another device (portable restore).
 * - The wrapped copy stored in prefs is useless without this device's
 *   Keystore, and the unwrapped key never touches disk.
 */
object KeyWrapper {
    private const val KS_ALIAS = "solina_master_wrap"
    private const val ANDROID_KS = "AndroidKeyStore"

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KS).apply { load(null) }
        (ks.getKey(KS_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, ANDROID_KS
        )
        gen.init(
            KeyGenParameterSpec.Builder(
                KS_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /** Returns [iv || wrappedKey] as hex, to persist instead of the raw key. */
    fun wrap(rawKey: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, keystoreKey())
        return (c.iv + c.doFinal(rawKey)).joinToString("") { "%02x".format(it) }
    }

    fun unwrap(wrappedHex: String): ByteArray? = runCatching {
        val data = wrappedHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, data, 0, 12))
        c.doFinal(data, 12, data.size - 12)
    }.getOrNull()
}