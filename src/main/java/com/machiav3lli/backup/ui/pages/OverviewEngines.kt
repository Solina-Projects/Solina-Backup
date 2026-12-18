/*
 * Neo Backup: open-source apps backup and restore app.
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
package com.machiav3lli.backup.ui.pages

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.text.format.Formatter
import com.machiav3lli.backup.NeoApp
import com.machiav3lli.backup.R
import com.machiav3lli.backup.SolinaNative
import com.machiav3lli.backup.data.entity.Package
import com.machiav3lli.backup.data.entity.StorageFile
import com.machiav3lli.backup.utils.backupDirConfigured
import com.machiav3lli.backup.utils.extensions.Android
import com.machiav3lli.backup.utils.extensions.localizedDigits
import java.io.File
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/**
 * Real engines behind the new Home overview (Solina Backup).
 *
 * Every number shown on Home comes from a real query (MediaStore, SMS /
 * call-log / contacts providers, Neo's own package + backup database) and
 * every backup button runs a real engine: Neo's batch backup for apps and
 * special packages, a vCard export for contacts, a MediaStore file copy
 * for photos/videos, and a settings snapshot for the system. Nothing here
 * is mocked: a query that fails (e.g. a missing runtime permission)
 * returns null and the UI says so instead of inventing a number.
 */

/** One special (virtual) package that Neo can back up, e.g. Wi-Fi or wallpaper. */
data class SpecialStat(
    val packageName: String,
    val label: String,
    val backupBytes: Long?,
    /** true when the engine reads files under /data and therefore needs root */
    val needsRoot: Boolean,
)

data class CategoryStats(
    val appsCount: Int,
    val appsWithBackup: Int,
    val backupsTotalBytes: Long,
    val apkTotalBytes: Long,
    val lastBackupMillis: Long?,
    val smsCount: Int?,
    val smsBytes: Long?,
    val mmsCount: Int?,
    val callLogCount: Int?,
    val contactsCount: Int?,
    val mediaCount: Int?,
    val mediaBytes: Long?,
    val systemSpecials: List<SpecialStat>,
)

data class ExportResult(
    val count: Int,
    val bytes: Long,
    val fileName: String,
    /** SHA-256 of the exported bytes (Rust engine, Kotlin fallback), if hashed. */
    val sha256: String? = null,
    /** True when the written files were re-hashed and matched the manifest. */
    val verified: Boolean = false,
)

internal fun exportKey(password: String): ByteArray {
    val salt = "SolinaBackup/v1".toByteArray(Charsets.UTF_8)
    val spec = PBEKeySpec(password.toCharArray(), salt, 310_000, 256)
    val key = SecretKeyFactory.getInstance("PBKDF2withHmacSHA256").generateSecret(spec).encoded
    return key
}

internal fun exportPassword(): String? {
    val password = pref_password.value.takeIf { it.isNotBlank() }
    check(password != null || pref_encryption_mode.value == com.machiav3lli.backup.ENCRYPTION.NONE.ordinal) {
        "A password is required for private Home exports"
    }
    return password
}

fun decryptExportFile(encFile: File, output: File): Boolean {
    val password = exportPassword() ?: return false
    val key = exportKey(password)
    val header = ByteArray(7)
    encFile.inputStream().use { it.read(header) }
    if (header.decodeToString() == "SLMETA1") {
        output.writeBytes(openDocument(encFile.readBytes(), key))
        return true
    }
    return SolinaNative.aesDecryptFile(encFile.absolutePath, output.absolutePath,
        key.joinToString("") { "%02x".format(it) })
}

fun verifyExportManifest(manifestJson: String): Boolean =
    SolinaNative.verifyManifest(manifestJson)

fun formatBytes(context: Context, bytes: Long): String =
    Formatter.formatFileSize(context, bytes)

/**
 * Maps an engine failure to a localized sentence. A raw `it.message`
 * ("could not write contacts-… vcf", "cannot open content://…") must never
 * reach the UI: it is English, technical and often untranslatable.
 */
fun solinaErrorText(context: Context, error: Throwable): String = when {
    error is SecurityException ->
        context.getString(R.string.solina_error_permission)

    error.message == "backup location not configured" ->
        context.getString(R.string.solina_error_no_location)

    error.message?.startsWith("could not write") == true ->
        context.getString(R.string.solina_error_write)

    error.message?.contains("files failed to copy") == true ->
        context.getString(R.string.solina_partial_media, error.message?.substringBefore(' ')?.toIntOrNull() ?: 1)

    error.message == "No accessible media" -> context.getString(R.string.solina_empty_media)

    else -> context.getString(R.string.solina_error_generic)
}

/** Jalali (Persian) date when the device locale is Persian, Gregorian otherwise. */
fun formatBackupDate(epochMillis: Long): String {
    return if (Locale.getDefault().language == "fa") {
        try {
            // Ask ICU for a Persian-calendar instance via locale, rather
            // than referencing the PersianCalendar class directly.
            val cal = android.icu.util.Calendar.getInstance(
                android.icu.util.ULocale("fa_IR@calendar=persian")
            )
            cal.timeInMillis = epochMillis
            val year = cal.get(android.icu.util.Calendar.YEAR)
            val month = cal.get(android.icu.util.Calendar.MONTH) + 1
            val day = cal.get(android.icu.util.Calendar.DATE)
            val time = SimpleDateFormat("HH:mm", Locale("fa"))
                .format(Date(epochMillis))
            "%04d/%02d/%02d %s".format(year, month, day, time).localizedDigits()
        } catch (_: Throwable) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(Date(epochMillis))
        }
    } else {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(Date(epochMillis))
    }
}

fun timestampFileSuffix(): String =
    SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())

//------------------------------------------------------------------------------------------ stats

private fun countQuery(
    context: Context,
    uri: Uri,
    projection: Array<String>? = null,
    selection: String? = null,
    selectionArgs: Array<String>? = null,
): Int? {
    return try {
        context.contentResolver.query(uri, projection, selection, selectionArgs, null)
            ?.use { it.count }
    } catch (_: SecurityException) {
        null
    } catch (_: Throwable) {
        null
    }
}

/** Real SMS/MMS + call-log numbers. Null when the runtime permission is missing. */
fun queryMessageStats(context: Context): Triple<Int?, Long?, Int?> {
    val smsCount = countQuery(context, Telephony.Sms.CONTENT_URI, arrayOf("_id"))
    var smsBytes: Long? = null
    if (smsCount != null) {
        smsBytes = try {
            var total = 0L
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf("body"),
                null,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    total += (cursor.getString(0)?.length ?: 0).toLong()
                }
            }
            total
        } catch (_: SecurityException) {
            null
        } catch (_: Throwable) {
            null
        }
    }
    val mmsCount = countQuery(context, Telephony.Mms.CONTENT_URI, arrayOf("_id"))
    return Triple(smsCount, smsBytes, mmsCount)
}

fun queryCallLogCount(context: Context): Int? =
    countQuery(context, CallLog.Calls.CONTENT_URI, arrayOf("_id"))

fun queryContactsCount(context: Context): Int? =
    countQuery(
        context,
        ContactsContract.Contacts.CONTENT_URI,
        arrayOf(ContactsContract.Contacts._ID)
    )

/** Real photo/video totals from MediaStore (DCIM / Pictures / Movies only). */
fun queryMediaStats(context: Context): Pair<Int?, Long?> {
    return try {
        var count = 0
        var bytes = 0L
        val cr = context.contentResolver
        val imageSelection: String?
        val videoSelection: String?
        if (Android.minSDK(Build.VERSION_CODES.Q)) {
            imageSelection =
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            videoSelection =
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            val imageArgs = arrayOf("DCIM/%", "Pictures/%")
            val videoArgs = arrayOf("DCIM/%", "Movies/%")
            cr.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns.SIZE),
                imageSelection, imageArgs, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    count++
                    bytes += cursor.getLong(0)
                }
            }
            cr.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns.SIZE),
                videoSelection, videoArgs, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    count++
                    bytes += cursor.getLong(0)
                }
            }
        } else {
            // API < 29 has no RELATIVE_PATH; filter on the file path instead.
            val selection =
                "${MediaStore.MediaColumns.DATA} LIKE ? OR ${MediaStore.MediaColumns.DATA} LIKE ? OR ${MediaStore.MediaColumns.DATA} LIKE ?"
            val args = arrayOf("%/DCIM/%", "%/Pictures/%", "%/Movies/%")
            cr.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns.SIZE),
                selection, args, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    count++
                    bytes += cursor.getLong(0)
                }
            }
            cr.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns.SIZE),
                selection, args, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    count++
                    bytes += cursor.getLong(0)
                }
            }
        }
        Pair(count, bytes)
    } catch (_: SecurityException) {
        Pair(null, null)
    } catch (_: Throwable) {
        Pair(null, null)
    }
}

fun computeCategoryStats(context: Context, packages: List<Package>): CategoryStats {
    val apps = packages.filter { !it.isSpecial }
    val backupsTotal = apps.sumOf { app -> app.backupList.sumOf { it.size } }
    val apkTotal = apps.sumOf { pkg ->
        runCatching {
            var size = 0L
            pkg.packageInfo.sourceDir?.let { size += File(it).length() }
            pkg.packageInfo.splitSourceDirs.forEach { size += File(it).length() }
            size
        }.getOrDefault(0L)
    }
    val lastBackup = packages
        .flatMap { it.backupList }
        .maxOfOrNull { it.backupDate }
        ?.atZone(ZoneId.systemDefault())
        ?.toInstant()
        ?.toEpochMilli()
    val (smsCount, smsBytes, mmsCount) = queryMessageStats(context)
    val (mediaCount, mediaBytes) = queryMediaStats(context)
    val specials = packages
        .filter { it.isSpecial }
        .filter { it.packageName != "special.smsmms.json" && it.packageName != "special.calllogs.json" }
        .map {
            SpecialStat(
                packageName = it.packageName,
                label = it.packageInfo.packageLabel,
                backupBytes = it.latestBackup?.size,
                // every remaining special reads files under /data
                needsRoot = true
            )
        }
    return CategoryStats(
        appsCount = apps.size,
        appsWithBackup = packages.count { it.latestBackup != null },
        backupsTotalBytes = backupsTotal,
        apkTotalBytes = apkTotal,
        lastBackupMillis = lastBackup,
        smsCount = smsCount,
        smsBytes = smsBytes,
        mmsCount = mmsCount,
        callLogCount = queryCallLogCount(context),
        contactsCount = queryContactsCount(context),
        mediaCount = mediaCount,
        mediaBytes = mediaBytes,
        systemSpecials = specials
    )
}

//------------------------------------------------------------------------------------------ storage

data class BackupVolume(
    val label: String,
    val path: String,
    val uuid: String?,
    val isRemovable: Boolean,
    val totalBytes: Long,
    val freeBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedFraction: Float get() = if (totalBytes > 0) usedBytes.toFloat() / totalBytes else 0f
}

private fun statFsVolume(context: Context, dir: File): BackupVolume? {
    return try {
        val stat = StatFs(dir.path)
        val total = stat.blockCountLong * stat.blockSizeLong
        val free = stat.availableBlocksLong * stat.blockSizeLong
        val sm = context.getSystemService(StorageManager::class.java)
        val volume = if (Android.minSDK(Build.VERSION_CODES.N)) {
            runCatching { sm?.getStorageVolume(dir) }.getOrNull()
        } else null
        val uuid = volume?.uuid
            ?: dir.path.split("/").getOrNull(2)?.takeIf { it.contains("-") }
        val label = runCatching { volume?.getDescription(context) }.getOrNull()
            ?: context.getString(
                if (uuid == null) R.string.solina_storage_internal
                else R.string.solina_storage_external
            )
        BackupVolume(
            label = label,
            path = dir.path,
            uuid = uuid,
            isRemovable = volume?.isRemovable ?: (uuid != null),
            totalBytes = total,
            freeBytes = free
        )
    } catch (_: Throwable) {
        null
    }
}

/** Every storage volume that can hold backups (internal + SD/USB when present). */
fun listBackupVolumes(context: Context): List<BackupVolume> =
    context.getExternalFilesDirs(null)
        .filterNotNull()
        .mapNotNull { statFsVolume(context, it) }
        .distinctBy { it.uuid ?: it.path }

/** The volume that currently holds the backup directory (internal if none is set yet). */
fun currentBackupVolume(context: Context): BackupVolume? {
    val volumes = listBackupVolumes(context)
    if (volumes.isEmpty()) return null
    val configured = runCatching { backupDirConfigured }.getOrNull()
        ?: return null
    return try {
        val uri = Uri.parse(configured)
        if (uri.scheme == "file") {
            uri.path?.let { statFsVolume(context, File(it)) }
        } else {
            val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            val uuid = treeId?.substringBefore(":")?.takeIf { it != "primary" }
            if (treeId == null) null else if (uuid == null) volumes.firstOrNull { !it.isRemovable }
            else volumes.firstOrNull { it.uuid == uuid }
        }
    } catch (_: Throwable) {
        null
    }
}

fun isBackupDirConfigured(): Boolean =
    runCatching { backupDirConfigured }.getOrNull() != null

/** Tree document id ("primary:" / "<uuid>:") used as the folder picker's start location. */
fun treeDocumentIdForVolume(volume: BackupVolume): String =
    "${volume.uuid ?: "primary"}:"

fun backupRootOrNull(): StorageFile? =
    runCatching { NeoApp.backupRoot }.getOrNull()

//------------------------------------------------------------------------------------------ contacts

private fun vcardEscape(value: String): String =
    value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
        .replace("\n", "\\n").replace("\r", "")

/**
 * Real contacts backup: reads every contact (name + phones + emails) and
 * writes one vCard file into the backup directory ("SolinaBackup" folder).
 * Returns the number of contacts and the file size.
 */
fun exportContactsVCard(context: Context): Result<ExportResult> {
    val root = backupRootOrNull()
        ?: return Result.failure(IllegalStateException("backup location not configured"))
    return try {
        val cr = context.contentResolver
        val cards = StringBuilder()
        // Preload all phones/emails in one query (avoids N+1 per-contact queries).
        val phonesByContact = mutableMapOf<String, List<String>>()
        val emailsByContact = mutableMapOf<String, List<String>>()
        cr.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.Data.CONTACT_ID,
                ContactsContract.Data.MIMETYPE,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Email.ADDRESS
            ),
            "${ContactsContract.Data.MIMETYPE} = ? OR ${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE
            ),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                val cid = c.getString(0)
                when (c.getString(1)) {
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE ->
                        c.getString(2)?.let {
                            phonesByContact[cid] = (phonesByContact[cid] ?: emptyList()) + it
                        }
                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE ->
                        c.getString(3)?.let {
                            emailsByContact[cid] = (emailsByContact[cid] ?: emptyList()) + it
                        }
                }
            }
        }
        var count = 0
        cr.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(
                ContactsContract.Contacts._ID,
                ContactsContract.Contacts.DISPLAY_NAME
            ),
            null, null, null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.Contacts._ID)
            val nameIdx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: ""
                cards.append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
                cards.append("FN:${vcardEscape(name)}\r\n")
                phonesByContact[id]?.forEach { number ->
                    cards.append("TEL;TYPE=VOICE:${vcardEscape(number)}\r\n")
                }
                emailsByContact[id]?.forEach { address ->
                    cards.append("EMAIL:${vcardEscape(address)}\r\n")
                }
                cards.append("END:VCARD\r\n")
                count++
            }
        }
        val fileName = "contacts-${timestampFileSuffix()}.vcf"
        val dir = root.ensureDirectory("SolinaBackup")
        val bytes = cards.toString().toByteArray()
        check(count > 0) { "No accessible contacts" }
        Result.success(saveDocument(dir, fileName, bytes, count))
    } catch (e: SecurityException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(e)
    }
}

//------------------------------------------------------------------------------------------ contacts restore

data class ContactsImportResult(val imported: Int, val skipped: Int)

/** One contact parsed out of a vCard 3.0 export. */
internal data class ParsedVCard(
    val name: String,
    val phones: List<String>,
    val emails: List<String>,
)

/**
 * Parses the FN/N, TEL and EMAIL lines of a vCard 3.0 file. Pure (no Android
 * provider, no I/O), so the import format is unit-testable on the JVM.
 */
internal fun parseVCards(text: String): List<ParsedVCard> {
    fun esc(s: String) = s.replace("\\;", ";").replace("\\,", ",").replace("\\n", "\n")
    val cards = mutableListOf<ParsedVCard>()
    text.split("BEGIN:VCARD").forEach { block ->
        if (block.isBlank()) return@forEach
        var name = ""
        val tels = mutableListOf<String>()
        val emails = mutableListOf<String>()
        for (raw in block.lines()) {
            val line = raw.trim().trimEnd('\r')
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val key = line.substringBefore(':')
            val value = esc(line.substringAfter(':'))
            when {
                key.equals("FN", true) || key.startsWith("FN;", true) -> name = value
                key.startsWith("N", true) && name.isEmpty() && !key.startsWith("NOTE", true) ->
                    name = value.substringBefore(';')
                key.startsWith("TEL", true) -> if (value.isNotBlank()) tels += value
                key.startsWith("EMAIL", true) -> if (value.isNotBlank()) emails += value
            }
        }
        if (name.isBlank() && tels.isEmpty() && emails.isEmpty()) return@forEach
        cards += ParsedVCard(name, tels, emails)
    }
    return cards
}

/**
 * Parse a simple vCard 3.0 file (FN/N, TEL, EMAIL) and batch-insert contacts
 * via ContentProviderOperations. Needs READ_CONTACTS + WRITE_CONTACTS.
 */
fun importContactsVCard(context: Context, vcfUri: Uri): Result<ContactsImportResult> {
    return try {
        val text = context.contentResolver.openInputStream(vcfUri)
            ?.bufferedReader(Charsets.UTF_8)?.readText()
            ?: return Result.failure(IllegalStateException("cannot read vcf"))
        val parsed = parseVCards(text)
        val blocks = text.split("BEGIN:VCARD").count { it.isNotBlank() }
        val ops = mutableListOf<ContentProviderOperation>()
        parsed.forEach { card ->
            val idx = ops.size
            ops += ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .build()
            if (card.name.isNotBlank()) ops += ContentProviderOperation
                .newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                .withValue(ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, card.name)
                .build()
            card.phones.forEach { tel -> ops += ContentProviderOperation
                .newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                .withValue(ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, tel)
                .build() }
            card.emails.forEach { mail -> ops += ContentProviderOperation
                .newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, idx)
                .withValue(ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, mail)
                .build() }
        }
        context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(ops))
        Result.success(ContactsImportResult(parsed.size, blocks - parsed.size))
    } catch (e: SecurityException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(e)
    }
}

/** True when a picked document is an encrypted Solina export (`*.enc`). */
private fun isEncryptedExport(context: Context, uri: Uri): Boolean {
    val name = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment
    return name?.endsWith(".enc", ignoreCase = true) == true
}

/**
 * Imports a picked contacts export. Contacts backups are encrypted in place
 * when an encryption password is configured, so a picked `*.enc` file is
 * decrypted with that password first (into the cache directory) and imported
 * from there; the plain copy never outlives the import.
 */
fun importContactsFromPickedUri(
    context: Context,
    uri: Uri,
): Result<ContactsImportResult> {
    if (!isEncryptedExport(context, uri)) return importContactsVCard(context, uri)
    val cacheDir = File(context.cacheDir, "solina-restore-${java.util.UUID.randomUUID()}")
    return try {
        cacheDir.mkdirs()
        val stamp = System.currentTimeMillis()
        val encrypted = File(cacheDir, "picked-$stamp.enc")
        val plain = File(cacheDir, "picked-$stamp.vcf")
        context.contentResolver.openInputStream(uri)?.use { input ->
            encrypted.outputStream().use { output -> input.copyTo(output) }
        } ?: return Result.failure(IllegalStateException("cannot read export"))
        if (!decryptExportFile(encrypted, plain))
            return Result.failure(IllegalStateException("cannot decrypt export"))
        importContactsVCard(context, Uri.fromFile(plain))
    } catch (e: Throwable) {
        Result.failure(e)
    } finally {
        runCatching { cacheDir.deleteRecursively() }
    }
}
//------------------------------------------------------------------------------------------ media

data class MediaItem(
    val contentUri: Uri,
    val displayName: String,
    val mimeType: String?,
    val size: Long,
    val album: String = "",
)

/** Lists the same DCIM / Pictures / Movies files the stats count. */
fun listMediaItems(context: Context): List<MediaItem> {
    val items = mutableListOf<MediaItem>()
    try {
        val cr = context.contentResolver
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        )
        val imageSelection: String?
        val videoSelection: String?
        val imageArgs: Array<String>?
        val videoArgs: Array<String>?
        if (Android.minSDK(Build.VERSION_CODES.Q)) {
            imageSelection =
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            videoSelection =
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
            imageArgs = arrayOf("DCIM/%", "Pictures/%")
            videoArgs = arrayOf("DCIM/%", "Movies/%")
        } else {
            imageSelection =
                "${MediaStore.MediaColumns.DATA} LIKE ? OR ${MediaStore.MediaColumns.DATA} LIKE ? OR ${MediaStore.MediaColumns.DATA} LIKE ?"
            videoSelection = imageSelection
            imageArgs = arrayOf("%/DCIM/%", "%/Pictures/%", "%/Movies/%")
            videoArgs = imageArgs
        }
        cr.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, imageSelection, imageArgs, null
        )!!.use { cursor ->
            while (cursor.moveToNext()) {
                items.add(
                    MediaItem(
                        contentUri = ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            cursor.getLong(0)
                        ),
                        displayName = cursor.getString(1) ?: "image-${cursor.getLong(0)}.jpg",
                        mimeType = cursor.getString(2),
                        size = cursor.getLong(3),
                        album = cursor.getString(4).orEmpty().let {
                            if (Build.VERSION.SDK_INT >= 29) it else it.substringBeforeLast('/').substringAfterLast('/')
                        }
                    )
                )
            }
        }
        cr.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection, videoSelection, videoArgs, null
        )!!.use { cursor ->
            while (cursor.moveToNext()) {
                items.add(
                    MediaItem(
                        contentUri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            cursor.getLong(0)
                        ),
                        displayName = cursor.getString(1) ?: "video-${cursor.getLong(0)}.mp4",
                        mimeType = cursor.getString(2),
                        size = cursor.getLong(3),
                        album = cursor.getString(4).orEmpty().let {
                            if (Build.VERSION.SDK_INT >= 29) it else it.substringBeforeLast('/').substringAfterLast('/')
                        }
                    )
                )
            }
        }
    } catch (e: Exception) {
        throw e
    }
    return items
}

//------------------------------------------------------------------------------------------ system

/**
 * Real system backup that needs no root: a JSON snapshot of readable system
 * settings + device info, written into the backup directory ("SolinaBackup" folder).
 * Root-only system data (Wi-Fi passwords, wallpaper, accounts, bluetooth)
 * is backed up by Neo's own special packages instead (see System category).
 */
fun writeSystemSnapshot(context: Context): Result<ExportResult> {
    val root = backupRootOrNull()
        ?: return Result.failure(IllegalStateException("backup location not configured"))
    return try {
        val cr = context.contentResolver
        fun sys(key: String): String? =
            runCatching { Settings.System.getString(cr, key) }.getOrNull()
        fun secure(key: String): String? =
            runCatching { Settings.Secure.getString(cr, key) }.getOrNull()
        fun global(key: String): String? =
            runCatching { Settings.Global.getString(cr, key) }.getOrNull()
        fun esc(value: String?): String =
            (value ?: "").replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n")
        val json = StringBuilder()
        json.append("{\n")
        json.append("  \"app\": \"Solina Backup\",\n")
        json.append("  \"date\": \"${timestampFileSuffix()}\",\n")
        json.append("  \"device\": {\"manufacturer\": \"${esc(Build.MANUFACTURER)}\", \"model\": \"${esc(Build.MODEL)}\", \"device\": \"${esc(Build.DEVICE)}\", \"sdk\": ${Build.VERSION.SDK_INT}},\n")
        val systemKeys = listOf(
            "screen_brightness", "screen_brightness_mode", "screen_off_timeout",
            "accelerometer_rotation", "font_scale", "ringtone", "notification_sound",
            "alarm_alert", "vibrate_on", "haptic_feedback_enabled", "time_12_24"
        )
        val secureKeys = listOf(
            "default_input_method", "enabled_input_methods", "location_providers_allowed",
            "bluetooth_on", "wifi_on", "data_roaming"
        )
        val globalKeys = listOf(
            "airplane_mode_on", "auto_time", "auto_time_zone", "stay_on_while_plugged_in",
            "wifi_on", "bluetooth_on", "mobile_data", "device_name"
        )
        fun section(name: String, keys: List<String>, read: (String) -> String?) {
            json.append("  \"$name\": {")
            json.append(keys.joinToString(", ") { "\"$it\": \"${esc(read(it))}\"" })
            json.append("},\n")
        }
        section("system", systemKeys, ::sys)
        section("secure", secureKeys, ::secure)
        section("global", globalKeys, ::global)
        json.append("  \"note\": \"Readable-without-root settings snapshot. Root-only system data (Wi-Fi passwords, wallpaper, accounts, bluetooth) is backed up by Neo special packages.\"\n")
        json.append("}\n")
        val text = json.toString()
        val fileName = "system-snapshot-${timestampFileSuffix()}.json"
        val dir = root.ensureDirectory("SolinaBackup")
        Result.success(saveDocument(dir, fileName, text.toByteArray(), 1))
    } catch (e: Throwable) {
        Result.failure(e)
    }
}
