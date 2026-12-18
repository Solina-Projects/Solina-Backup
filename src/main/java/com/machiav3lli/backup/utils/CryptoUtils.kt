/*
 * OAndBackupX: open-source apps backup and restore app.
 * Copyright (C) 2020  Antonios Hazim
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.machiav3lli.backup.utils

import timber.log.Timber
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.nio.charset.StandardCharsets
import java.security.InvalidAlgorithmParameterException
import java.security.InvalidKeyException
import java.security.NoSuchAlgorithmException
import java.security.spec.InvalidKeySpecException
import java.security.spec.KeySpec
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.NoSuchPaddingException
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import java.security.SecureRandom

/**
 * Crypto. The class to handle encryption and decryption of streams.
 * Call `encryptStream` or `decryptStream` with a password and a salt or a better a secret key
 * (for performance reasons) and the class will wrap the given stream in return.
 *
 *
 * Android Keystore API is not used on purpose, because the key material needs to be portable for
 * uses cases when the device has been wiped or when backups are restored on another device.
 */

/**
 * Default salt, if no user specified salt is available to improve security.
 * Better a constant salt for the app that using no salt.
 */
val FALLBACK_SALT = "oandbackupx".toByteArray(StandardCharsets.UTF_8)
private const val ENCRYPTION_SETUP_FAILED = "Could not setup encryption"

/**
 * https://developer.android.com/guide/topics/security/cryptography#Cipher
 * TODO Starting SDK28 ChaCha20 is supported, which is far more faster than standard AES
 *   also raise the iterations' count
 * Maybe will implement it in the future as an option AES/ChaCha20
 *
 * The original choice was inspired by this blog post:
 * https://www.raywenderlich.com/778533-encryption-tutorial-for-android-getting-started
 */
private const val DEFAULT_SECRET_KEY_FACTORY_ALGORITHM = "PBKDF2withHmacSHA256"
const val CIPHER_ALGORITHM = "AES/GCM/NoPadding"
val DEFAULT_IV = ByteArray(Cipher.getInstance(CIPHER_ALGORITHM).blockSize) { 0 }
private const val DEFAULT_IV_BLOCK_SIZE = 32 // 256 bit

// Legacy iteration count kept ONLY for decrypting backups created by
// Neo Backup / older Solina builds. Archives written before the hardened KDF
// have no `.kdf` marker next to them, so restores use these parameters for
// them. Never used for new encryptions.
const val LEGACY_KDF_ITERATIONS = 2020

// Hardened iteration count (OWASP 2025 recommends 600k for PBKDF2-HmacSHA256;
// 310k is the mobile-friendly middle ground). Raise together with KEY_LENGTH
// when hardware allows.
private const val ITERATION_COUNT = 310_000
private const val KEY_LENGTH = 256

/** Iterations recorded in `.kdf` markers for newly encrypted archives. */
const val CURRENT_KDF_ITERATIONS = ITERATION_COUNT

/** Suffix of the marker file that records an archive's KDF parameters. */
const val KDF_MARKER_SUFFIX = ".kdf"

private const val KDF_MARKER_ALGORITHM = "pbkdf2-hmac-sha256"

/**
 * Marker text written next to an encrypted archive, e.g.
 * `pbkdf2-hmac-sha256:310000`. The archive name plus [KDF_MARKER_SUFFIX] is
 * the file name of the marker.
 */
fun kdfMarkerText(iterations: Int = CURRENT_KDF_ITERATIONS): String =
    "$KDF_MARKER_ALGORITHM:$iterations\n"

/**
 * Iteration count recorded by a `.kdf` marker. Null when the marker is
 * missing, malformed or out of a sane range; callers then fall back to
 * [LEGACY_KDF_ITERATIONS].
 */
fun parseKdfIterations(marker: String?): Int? =
    marker?.trim()
        ?.substringAfterLast(':')
        ?.toIntOrNull()
        ?.takeIf { it in 1_000..10_000_000 }

/**
 * Magic prefix of the plaintext KDF header written in front of the ciphertext
 * of password-encrypted archives, e.g. `SOLINAKDF1:310000\n`.
 *
 * The header makes an archive self-describing: a restore always knows the
 * PBKDF2 parameters, so a failed `.kdf` marker write can never lead to a new
 * archive being opened with the legacy key. Archives written before the
 * header start directly with the GCM ciphertext; ciphertext beginning with
 * these ASCII bytes is practically impossible, and a malformed header is
 * ignored (the payload is passed through untouched).
 */
const val KDF_HEADER_MAGIC = "SOLINAKDF1:"

/** Upper bound for a header line; anything longer is not treated as one. */
private const val KDF_HEADER_MAX_LENGTH = 64
private const val KDF2 = "SOLINAKDF2:"

fun archiveHeader(iv: ByteArray): String {
    require(iv.size == 12)
    return "$KDF2$CURRENT_KDF_ITERATIONS:" + iv.joinToString("") { "%02x".format(it) } + "\n"
}

/** The archive header for [iterations], terminated by a newline. */
fun kdfHeaderText(iterations: Int = CURRENT_KDF_ITERATIONS): String =
    "$KDF_HEADER_MAGIC$iterations\n"

/**
 * Iteration count a restore has to decrypt an archive's payload with: the
 * value recorded by the archive's own header, then the one from its `.kdf`
 * marker, and only then the legacy parameters. Precedence lives here so it is
 * unit tested instead of only inline in the restore action.
 */
fun resolveKdfIterations(headerIterations: Int?, markerIterations: Int?): Int =
    headerIterations ?: markerIterations ?: LEGACY_KDF_ITERATIONS

/**
 * An encrypted archive's self-describing header, split off from its payload.
 * [iterations] is null for archives without a (readable) header, which are
 * legacy archives; [stream] then still yields the complete payload.
 */
class EncryptedArchiveHeader(val iterations: Int?, val stream: InputStream, val archiveIv: ByteArray? = null) {
    val hasKdfHeader: Boolean get() = iterations != null
}

/**
 * Reads and strips the plaintext KDF header from an encrypted archive.
 * The returned stream starts at the first payload byte for both legacy and
 * current archives, so the caller can decrypt it with [iterations] (or the
 * legacy parameters when there is none).
 */
fun InputStream.readEncryptedHeader(): EncryptedArchiveHeader {
    val magic = KDF_HEADER_MAGIC.toByteArray(StandardCharsets.UTF_8)
    val buffered = if (this is BufferedInputStream) this else BufferedInputStream(this)
    val head = ByteArray(magic.size + KDF_HEADER_MAX_LENGTH)
    buffered.mark(head.size)
    var read = 0
    try {
        while (read < head.size) {
            val n = buffered.read(head, read, head.size - read)
            if (n <= 0) break
            read += n
        }
    } catch (_: IOException) {
        // Keep the payload as it is; reading it later reports the real error.
    }
    if (read >= magic.size && String(head, 0, magic.size, StandardCharsets.US_ASCII) == KDF2) {
        val end = (magic.size until read).firstOrNull { head[it] == 10.toByte() }
            ?: throw IOException("Incomplete archive header")
        val fields = String(head, 0, end, StandardCharsets.US_ASCII).split(':')
        if (fields.size != 3 || !fields[2].matches(Regex("[0-9a-f]{24}")))
            throw IOException("Invalid archive header")
        val iterations = parseKdfIterations(fields[1]) ?: throw IOException("Invalid KDF")
        val nonce = fields[2].chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val payload = ByteArrayInputStream(head, end + 1, read - end - 1)
        return EncryptedArchiveHeader(iterations, SequenceInputStream(payload, buffered), nonce)
    }
    if (read > magic.size && head.copyOfRange(0, magic.size).contentEquals(magic)) {
        val lineEnd = (magic.size until read).firstOrNull { head[it] == '\n'.code.toByte() }
        if (lineEnd != null) {
            val iterations = parseKdfIterations(String(head, 0, lineEnd, StandardCharsets.UTF_8))
            if (iterations != null) {
                val payload = ByteArrayInputStream(head, lineEnd + 1, read - lineEnd - 1)
                return EncryptedArchiveHeader(iterations, SequenceInputStream(payload, buffered))
            }
        }
    }
    buffered.reset()
    return EncryptedArchiveHeader(null, buffered)
}

@Throws(NoSuchAlgorithmException::class, InvalidKeySpecException::class)
fun generateKeyFromPassword(
    password: String,
    salt: ByteArray?,
    iterations: Int = ITERATION_COUNT,
    keyFactoryAlgorithm: String? = DEFAULT_SECRET_KEY_FACTORY_ALGORITHM,
    cipherAlgorithm: String = CIPHER_ALGORITHM
): SecretKey {
    val factory = SecretKeyFactory.getInstance(keyFactoryAlgorithm)
    val spec: KeySpec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_LENGTH)
    val keyBytes = factory.generateSecret(spec).encoded
    return SecretKeySpec(keyBytes, cipherAlgorithm.split(File.separator).toTypedArray()[0])
}

class CryptoSetupException(cause: Throwable? = null) : Exception(ENCRYPTION_SETUP_FAILED, cause)

fun handleCryptoException(e: Throwable): Throwable {
    Timber.e("$ENCRYPTION_SETUP_FAILED: ${e.message}")
    return CryptoSetupException(e)
}

@Throws(CryptoSetupException::class)
fun OutputStream.encryptStream(
    password: String,
    salt: ByteArray?,
    iv: ByteArray?,
    iterations: Int = ITERATION_COUNT,
): CipherOutputStream = try {
    val secret = generateKeyFromPassword(password, salt, iterations)
    this.encryptStream(secret, iv)
} catch (e: NoSuchAlgorithmException) {
    throw handleCryptoException(e)
} catch (e: InvalidKeySpecException) {
    throw handleCryptoException(e)
}

@Throws(CryptoSetupException::class)
fun OutputStream.encryptStream(
    secret: SecretKey?,
    iv: ByteArray?,
    cipherAlgorithm: String = CIPHER_ALGORITHM
): CipherOutputStream = try {
    val cipher = Cipher.getInstance(cipherAlgorithm)
    val ivParams = GCMParameterSpec(128, iv)
    cipher.init(Cipher.ENCRYPT_MODE, secret, ivParams)
    CipherOutputStream(this, cipher)
} catch (e: NoSuchAlgorithmException) {
    throw handleCryptoException(e)
} catch (e: InvalidKeyException) {
    throw handleCryptoException(e)
} catch (e: InvalidAlgorithmParameterException) {
    throw handleCryptoException(e)
} catch (e: NoSuchPaddingException) {
    throw handleCryptoException(e)
}

@Throws(CryptoSetupException::class)
fun InputStream.decryptStream(
    password: String,
    salt: ByteArray?,
    iv: ByteArray?,
    iterations: Int = ITERATION_COUNT,
): CipherInputStream = try {
    val secret = generateKeyFromPassword(password, salt, iterations)
    decryptStream(secret, iv)
} catch (e: NoSuchAlgorithmException) {
    throw handleCryptoException(e)
} catch (e: InvalidKeySpecException) {
    throw handleCryptoException(e)
}

@Throws(CryptoSetupException::class)
fun InputStream.decryptStream(
    secret: SecretKey?,
    iv: ByteArray?,
    cipherAlgorithm: String = CIPHER_ALGORITHM
): CipherInputStream = try {
    val cipher = Cipher.getInstance(cipherAlgorithm)
    val ivParams = GCMParameterSpec(128, iv ?: DEFAULT_IV)
    cipher.init(Cipher.DECRYPT_MODE, secret, ivParams)
    CipherInputStream(this, cipher)
} catch (e: NoSuchPaddingException) {
    throw handleCryptoException(e)
} catch (e: NoSuchAlgorithmException) {
    throw handleCryptoException(e)
} catch (e: InvalidAlgorithmParameterException) {
    throw handleCryptoException(e)
} catch (e: InvalidKeyException) {
    throw handleCryptoException(e)
}

fun initIv(cipherAlgorithm: String): ByteArray {
    val blockSize: Int = try {
        val cipher = Cipher.getInstance(cipherAlgorithm)
        cipher.blockSize
    } catch (_: NoSuchAlgorithmException) {
        // Fallback if the cipher has issues. Might lead to another exception later, but saves
        // the situation here. The use cipher might not match or will cause other exceptions
        // when used like this.
        DEFAULT_IV_BLOCK_SIZE
    } catch (_: NoSuchPaddingException) {
        DEFAULT_IV_BLOCK_SIZE
    }
    return ByteArray(blockSize).also { SecureRandom().nextBytes(it) }
}
