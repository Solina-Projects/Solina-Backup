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

import com.machiav3lli.backup.manager.tasks.SolinaHomeWorker
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.machiav3lli.backup.ALT_MODE_APK
import com.machiav3lli.backup.ALT_MODE_BOTH
import com.machiav3lli.backup.ALT_MODE_DATA
import com.machiav3lli.backup.BACKUP_DIRECTORY_INTENT
import com.machiav3lli.backup.NeoApp
import com.machiav3lli.backup.R
import com.machiav3lli.backup.manager.handler.ShellHandler.Companion.isLikeRoot
import com.machiav3lli.backup.manager.tasks.RefreshBackupsWorker
import com.machiav3lli.backup.ui.activities.NeoActivity
import com.machiav3lli.backup.ui.compose.theme.Sizes
import com.machiav3lli.backup.ui.compose.theme.Spacing
import com.machiav3lli.backup.ui.compose.icons.Phosphor
import com.machiav3lli.backup.ui.compose.icons.phosphor.AddressBook
import com.machiav3lli.backup.ui.compose.icons.phosphor.ArchiveTray
import com.machiav3lli.backup.ui.compose.icons.phosphor.ChatDots
import com.machiav3lli.backup.ui.compose.icons.phosphor.CaretDown
import com.machiav3lli.backup.ui.compose.icons.phosphor.Clock
import com.machiav3lli.backup.ui.compose.icons.phosphor.FolderNotch
import com.machiav3lli.backup.ui.compose.icons.phosphor.GearSix
import com.machiav3lli.backup.ui.compose.icons.phosphor.HardDrives
import com.machiav3lli.backup.ui.compose.icons.phosphor.Info
import com.machiav3lli.backup.ui.compose.icons.phosphor.Play
import com.machiav3lli.backup.ui.compose.icons.phosphor.ShieldCheckered
import com.machiav3lli.backup.ui.compose.icons.phosphor.Warning
import com.machiav3lli.backup.ui.dialogs.ActionsDialogUI
import com.machiav3lli.backup.ui.dialogs.BaseDialog
import com.machiav3lli.backup.ui.navigation.NavItem
import com.machiav3lli.backup.utils.altModeToMode
import com.machiav3lli.backup.utils.extensions.koinNeoViewModel
import com.machiav3lli.backup.utils.extensions.localizedDigits
import com.machiav3lli.backup.utils.setBackupDir
import com.machiav3lli.backup.viewmodels.HomeVM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * New Home overview (Solina Backup style, after the Swift Backup screenshots).
 *
 * This is an overview, NOT a second app list: the app list lives on
 * "App Management". Every element here is wired to a real flow or real
 * data — the status card reads the real root state and the real last
 * backup time, Quick Backup starts Neo's real batch backup, the storage
 * bar reads real StatFs numbers for the real backup volume and the
 * storage choice really changes Neo's backup location, and every
 * category opens a detail sheet whose buttons run real engines
 * (Neo batch backup for apps + specials, vCard export for contacts,
 * MediaStore copy for photos/videos, settings snapshot for the system).
 */
@Composable
fun OverviewPage(
    homeVM: HomeVM = koinNeoViewModel(),
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val activity = LocalActivity.current as NeoActivity
    val scope = rememberCoroutineScope()
    val openPage = LocalOpenMainPage.current

    val mainState by homeVM.state.collectAsStateWithLifecycle()

    // Real root state, detected off the main thread (su check must never
    // run synchronously at launch). null = still checking.
    var rootMode by remember { mutableStateOf<Boolean?>(null) }
    var stats by remember { mutableStateOf<CategoryStats?>(null) }
    var storage by remember { mutableStateOf<BackupVolume?>(null) }
    var storageConfigured by remember { mutableStateOf(true) }
    var openCategory by remember { mutableStateOf<OverviewCategory?>(null) }
    var openStorageChooser by remember { mutableStateOf(false) }
    var showRootInfo by remember { mutableStateOf(false) }
    var quickSheet by remember { mutableStateOf(false) }
    val work = remember(context) {
        androidx.work.WorkManager.getInstance(context).getWorkInfosByTagFlow(SolinaHomeWorker.TAG)
    }.collectAsStateWithLifecycle(initialValue = emptyList()).value
    var lastExport by remember { mutableStateOf<Long?>(null) }
    var failed by remember { mutableStateOf(emptyList<OverviewCategory>()) }

    fun refreshStorage() {
        scope.launch(Dispatchers.IO) {
            val volume = currentBackupVolume(context)
            val configured = isBackupDirConfigured()
            withContext(Dispatchers.Main) {
                storage = volume
                storageConfigured = configured
                val dest = runCatching { com.machiav3lli.backup.utils.backupDirConfigured }.getOrNull()
                val history = context.getSharedPreferences("solina_results", android.content.Context.MODE_PRIVATE)
                val categories = listOf(OverviewCategory.MEDIA, OverviewCategory.CONTACTS, OverviewCategory.SYSTEM)
                failed = categories.filter { history.getBoolean("$dest/${it.name.lowercase()}/failed", false) }
                lastExport = categories.maxOf { history.getLong("$dest/${it.name.lowercase()}/time", 0L) }.takeIf { it > 0 }
            }
        }
    }

    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            val root = runCatching { isLikeRoot == true }.getOrDefault(false)
            withContext(Dispatchers.Main) { rootMode = root }
        }
        refreshStorage()
    }

    LaunchedEffect(mainState.packages, work.map { it.state }) {
        refreshStorage()
        launch(Dispatchers.IO) {
            val computed = computeCategoryStats(context, mainState.packages)
            withContext(Dispatchers.Main) { stats = computed }
        }
    }

    // Folder picker (Neo's own backup-location picker): the chosen folder
    // really becomes the backup location via setBackupDir.
    val folderPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                result.data?.data?.let { uri ->
                    val flags = result.data!!.flags and
                        (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(uri, flags)
                    }
                    setBackupDir(uri)
                    NeoApp.backupRoot = null
                    RefreshBackupsWorker.enqueueFullRefresh()
                    refreshStorage()
                    Toast.makeText(
                        context,
                        resources.getString(R.string.solina_backup_location_changed),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

    fun launchFolderPicker(volume: BackupVolume?) {
        val intent = Intent(BACKUP_DIRECTORY_INTENT)
        volume?.let {
            runCatching {
                val treeUri = DocumentsContract.buildTreeDocumentUri(
                    "com.android.externalstorage.documents",
                    treeDocumentIdForVolume(it)
                )
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, treeUri)
            }
        }
        folderPicker.launch(intent)
    }

    val isRoot = rootMode == true
    val quickTargets = remember(mainState.packages) {
        mainState.packages.filter { it.isInstalled && !it.isSpecial }
    }

    OverviewContent(
        state = OverviewUiState(
            rootMode = rootMode,
            lastBackupMillis = listOfNotNull(stats?.lastBackupMillis, lastExport).maxOrNull(),
            exporting = work.any { it.state == androidx.work.WorkInfo.State.RUNNING },
            failedExports = failed,
            stats = stats,
            volume = storage,
            storageConfigured = storageConfigured,
        ),
        onRootInfo = { showRootInfo = true },
        onQuickBackup = { quickSheet = true },
        onRestore = { openPage(NavItem.Restore) },
        onChooseStorage = { openStorageChooser = true },
        onOpenCategory = { openCategory = it },
    )

    // ---- dialogs ----
    if (showRootInfo) BaseDialog(onDismiss = { showRootInfo = false }) {
        ActionsDialogUI(
            titleText = stringResource(
                if (isRoot) R.string.solina_mode_root else R.string.solina_mode_nonroot
            ),
            messageText = stringResource(
                if (isRoot) R.string.solina_root_active else R.string.solina_root_howto
            ),
            onDismiss = { showRootInfo = false },
            primaryText = stringResource(R.string.dialog_ok),
            primaryAction = {}
        )
    }

    if (quickSheet) {
        QuickBackupSheet(
            stats = stats,
            isRoot = isRoot,
            onBackupApps = {
                val mode = altModeToMode(
                    if (isRoot) ALT_MODE_BOTH else ALT_MODE_APK,
                    true
                )
                activity.startBatchAction(
                    true,
                    selectedPackageNames = quickTargets.map { it.packageName },
                    selectedModes = quickTargets.map { mode }
                )
            },
            onDismiss = { quickSheet = false }
        )
    }

    if (openStorageChooser) {
        StorageChooserDialog(
            onDismiss = { openStorageChooser = false },
            onChoose = { volume ->
                openStorageChooser = false
                launchFolderPicker(volume)
            }
        )
    }

    openCategory?.let { category ->
        CategoryDialog(
            category = category,
            stats = stats,
            isRoot = isRoot,
            onDismiss = { openCategory = null },
            onOpenApps = {
                openCategory = null
                openPage(NavItem.AppManagement)
            }
        )
    }
}

@Composable
private fun StorageChooserDialog(
    onDismiss: () -> Unit,
    onChoose: (BackupVolume) -> Unit,
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    var volumes by remember { mutableStateOf<List<BackupVolume>?>(null) }
    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            val list = listBackupVolumes(context)
            withContext(Dispatchers.Main) { volumes = list }
        }
    }
    BaseDialog(onDismiss = onDismiss) {
        // Transparent: the dialog surface already paints the container.
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.sm),
            colors = CardDefaults.cardColors(
                containerColor = Color.Transparent
            )
        ) {
            Column(
                modifier = Modifier.padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Text(
                    text = stringResource(R.string.solina_storage_choose),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = stringResource(R.string.solina_storage_choose_hint),
                    style = MaterialTheme.typography.bodyMedium
                )
                val list = volumes
                if (list == null) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                } else {
                    list.forEach { volume ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onChoose(volume) }
                        ) {
                            Column(modifier = Modifier.padding(Spacing.md)) {
                                Text(
                                    text = volume.label +
                                        if (volume.isRemovable) " (${stringResource(R.string.solina_storage_external)})"
                                        else " (${stringResource(R.string.solina_storage_internal)})",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = stringResource(
                                        R.string.solina_storage_free,
                                        formatBytes(context, volume.freeBytes),
                                        formatBytes(context, volume.totalBytes)
                                    ),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(text = stringResource(R.string.dialogCancel))
                }
            }
        }
    }
}

/**
 * One category opened section-by-section. Every row either runs a real
 * engine or, when its engine cannot run (root-only special without root),
 * says so instead of pretending — no dead rows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDialog(
    category: OverviewCategory,
    stats: CategoryStats?,
    isRoot: Boolean,
    onDismiss: () -> Unit,
    onOpenApps: () -> Unit,
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val activity = LocalActivity.current as NeoActivity
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    var mediaProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    fun toast(text: String) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    fun backupSpecial(packageName: String) {
        running = packageName
        result = null
        activity.startBatchAction(
            true,
            selectedPackageNames = listOf(packageName),
            selectedModes = listOf(altModeToMode(ALT_MODE_DATA, true))
        )
        running = null
        result = resources.getString(R.string.solina_backup_started)
        toast(resources.getString(R.string.solina_backup_started))
    }

    // Media runtime permission (Android 13+): request it when the user
    // taps backup, then run the copy once granted.
    var pendingMediaBackup by remember { mutableStateOf(false) }
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.isNotEmpty() && granted.values.all { it }) pendingMediaBackup = true
        else toast(resources.getString(R.string.solina_no_permission))
    }

    fun runMediaBackup() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val hasPermission = permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (!hasPermission) {
            mediaPermissionLauncher.launch(permissions)
            return
        }
        running = "media"
        result = null
        mediaProgress = Pair(0, 0)
        scope.launch(Dispatchers.IO) {
            val outcome = SolinaHomeWorker.submit(context, "media") { copied, total ->
                scope.launch { mediaProgress = Pair(copied, total) }
            }
            withContext(Dispatchers.Main) {
                running = null
                mediaProgress = null
                result = outcome.fold(
                    onSuccess = {
                        resources.getString(
                            R.string.solina_backup_done,
                            resources.getString(
                                R.string.solina_cat_media_sub,
                                it.count,
                                formatBytes(context, it.bytes)
                            ) + if (it.verified) " · SHA-256 ✓" else ""
                        )
                    },
                    onFailure = {
                        resources.getString(
                            R.string.solina_backup_failed,
                            solinaErrorText(context, it)
                        )
                    }
                )
                toast(result ?: "")
            }
        }
    }

    LaunchedEffect(pendingMediaBackup) {
        if (pendingMediaBackup) {
            pendingMediaBackup = false
            runMediaBackup()
        }
    }

    var contactsPreview by remember { mutableStateOf(emptyList<ParsedVCard>()) }
    val contactsRestorePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            running = "preview"
            contactsPreview = emptyList()
            result = null
            scope.launch {
                val preview = withContext(Dispatchers.IO) { previewContacts(context, uri) }
                running = null
                contactsPreview = preview.getOrElse {
                    result = solinaErrorText(context, it)
                    emptyList()
                }
            }
        }
    }

    val writeContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed && contactsPreview.isNotEmpty()) {
            val contacts = contactsPreview
            contactsPreview = emptyList()
            running = "restore-contacts"
            scope.launch {
                val outcome = withContext(Dispatchers.IO) { insertContacts(context, contacts) }
                running = null
                result = outcome.fold(
                    onSuccess = { resources.getString(R.string.solina_contacts_imported, it.imported) },
                    onFailure = { resources.getString(R.string.solina_contact_partial) }
                )
                toast(result.orEmpty())
            }
        } else toast(resources.getString(R.string.solina_no_permission))
    }

    fun runContactsBackup() {
        running = "contacts"
        result = null
        scope.launch(Dispatchers.IO) {
            val outcome = SolinaHomeWorker.submit(context, "contacts")
            withContext(Dispatchers.Main) {
                running = null
                result = outcome.fold(
                    onSuccess = {
                        resources.getString(
                            R.string.solina_backup_done,
                            resources.getString(R.string.solina_cat_contacts_sub, it.count) +
                                (it.sha256?.let { hash -> " · SHA-256 ${hash.take(12)}…" } ?: "")
                        )
                    },
                    onFailure = {
                        resources.getString(R.string.solina_backup_failed, solinaErrorText(context, it))
                    }
                )
                toast(result ?: "")
            }
        }
    }

    val readContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) runContactsBackup() else toast(resources.getString(R.string.solina_no_permission))
    }

    fun runSystemSnapshot() {
        running = "snapshot"
        result = null
        scope.launch(Dispatchers.IO) {
            val outcome = SolinaHomeWorker.submit(context, "system")
            withContext(Dispatchers.Main) {
                running = null
                result = outcome.fold(
                    onSuccess = {
                        resources.getString(
                            R.string.solina_backup_done,
                            it.fileName +
                                (it.sha256?.let { hash -> " · SHA-256 ${hash.take(12)}…" } ?: "")
                        )
                    },
                    onFailure = {
                        resources.getString(R.string.solina_backup_failed, solinaErrorText(context, it))
                    }
                )
                toast(result ?: "")
            }
        }
    }

    val title = stringResource(
        when (category) {
            OverviewCategory.APPS -> R.string.solina_cat_apps
            OverviewCategory.MEDIA -> R.string.solina_cat_media
            OverviewCategory.MESSAGES -> R.string.solina_cat_messages
            OverviewCategory.CONTACTS -> R.string.solina_cat_contacts
            OverviewCategory.SYSTEM -> R.string.solina_cat_system
        }
    )

    // Per-category actions are a long list, so they open in a bottom sheet:
    // it grows with the content, is reachable one-handed and reads correctly
    // in RTL, where a centred dialog pushes the buttons under the thumb.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = Spacing.lg)
                .padding(bottom = Spacing.xl)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
            if (category in listOf(OverviewCategory.MEDIA, OverviewCategory.CONTACTS, OverviewCategory.SYSTEM))
                ExportPrivacy()

            when (category) {
                OverviewCategory.APPS -> {
                    val s = stats
                    Text(
                        text = if (s != null) stringResource(
                            R.string.solina_cat_apps_sub,
                            s.appsCount,
                            formatBytes(context, s.backupsTotalBytes)
                        ) else stringResource(R.string.solina_unknown),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(if (isRoot) R.string.solina_cat_apps_hint else R.string.solina_apk_only),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(onClick = onOpenApps, modifier = Modifier.fillMaxWidth()) {
                        Text(text = stringResource(R.string.solina_open_apps))
                    }
                }

                OverviewCategory.MEDIA -> {
                    val s = stats
                    Text(
                        text = if (s?.mediaCount != null && s.mediaBytes != null)
                            stringResource(
                                R.string.solina_cat_media_sub,
                                s.mediaCount,
                                formatBytes(context, s.mediaBytes)
                            )
                        else stringResource(R.string.solina_no_permission),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    mediaProgress?.let { (copied, total) ->
                        Text(
                            text = "$copied / $total",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        LinearProgressIndicator(
                            progress = { if (total > 0) copied.toFloat() / total else 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Button(
                        onClick = { runMediaBackup() },
                        enabled = running == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.solina_backup_now))
                    }
                    // The newest media manifest is written together with the
                    // copies; re-hashing it proves the files still match.
                    OutlinedButton(
                        onClick = {
                            running = "verify-media"
                            result = null
                            scope.launch(Dispatchers.IO) {
                                val verified = verifyLatestMediaManifest()
                                withContext(Dispatchers.Main) {
                                    running = null
                                    result = resources.getString(
                                        if (verified) R.string.solina_verify_ok
                                        else R.string.solina_verify_failed
                                    )
                                    toast(result ?: "")
                                }
                            }
                        },
                        enabled = running == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.solina_verify_exports))
                    }
                    MediaRecovery(running == null, result)
                }

                OverviewCategory.MESSAGES -> {
                    val s = stats
                    DialogItemRow(
                        title = stringResource(R.string.solina_sms),
                        subtitle = if (s?.smsCount != null) stringResource(
                            R.string.solina_cat_messages_sub,
                            s.smsCount,
                            s.mmsCount ?: 0
                        ) else stringResource(R.string.solina_no_permission),
                        running = running == "special.smsmms.json",
                        onBackup = { backupSpecial("special.smsmms.json") }
                    )
                    DialogItemRow(
                        title = stringResource(R.string.solina_call_logs),
                        subtitle = if (s?.callLogCount != null)
                            pluralStringResource(
                                R.plurals.solina_cat_system_sub,
                                s.callLogCount,
                                s.callLogCount,
                            )
                        else stringResource(R.string.solina_no_permission),
                        running = running == "special.calllogs.json",
                        onBackup = { backupSpecial("special.calllogs.json") }
                    )
                    Text(
                        text = stringResource(R.string.solina_messages_hint),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                OverviewCategory.CONTACTS -> {
                    val s = stats
                    Text(
                        text = if (s?.contactsCount != null)
                            stringResource(R.string.solina_cat_contacts_sub, s.contactsCount)
                        else stringResource(R.string.solina_no_permission),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.solina_contacts_hint),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = { readContacts.launch(Manifest.permission.READ_CONTACTS) },
                        enabled = running == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.solina_backup_now))
                    }
                    OutlinedButton(
                        onClick = { contactsRestorePicker.launch(arrayOf("*/*")) },
                        enabled = running == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(text = stringResource(R.string.solina_contacts_restore))
                    }
                    if (contactsPreview.isNotEmpty()) {
                        Text(stringResource(R.string.solina_contact_preview, contactsPreview.size))
                        Text(contactsPreview.take(3).joinToString("\n") { it.name })
                        Button(
                            onClick = { writeContacts.launch(Manifest.permission.WRITE_CONTACTS) },
                            enabled = running == null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.solina_import_confirm)) }
                    }
                    Text(
                        text = stringResource(R.string.solina_contacts_restore_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                OverviewCategory.SYSTEM -> {
                    DialogItemRow(
                        title = stringResource(R.string.solina_settings_snapshot),
                        subtitle = stringResource(R.string.solina_snapshot_hint),
                        running = running == "snapshot",
                        onBackup = { runSystemSnapshot() }
                    )
                    val specials = stats?.systemSpecials ?: emptyList()
                    specials.forEach { special ->
                        DialogItemRow(
                            title = special.label.trim(),
                            subtitle = special.backupBytes?.let {
                                formatBytes(context, it)
                            } ?: stringResource(R.string.solina_unknown),
                            running = running == special.packageName,
                            needsRoot = special.needsRoot && !isRoot,
                            onBackup = {
                                backupSpecial(special.packageName)
                            }
                        )
                    }
                    if (specials.isEmpty()) {
                        Text(
                            text = stringResource(R.string.solina_no_system_specials),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            result?.let {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Phosphor.Info,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(Spacing.sm))
                    Text(text = it, style = MaterialTheme.typography.bodyMedium)
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(text = stringResource(R.string.dialogCancel))
            }
        }
    }
}

@Composable
private fun DialogItemRow(
    title: String,
    subtitle: String,
    running: Boolean,
    needsRoot: Boolean = false,
    onBackup: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(text = subtitle, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.width(Spacing.sm))
        if (needsRoot) {
            Text(
                text = stringResource(R.string.solina_needs_root),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        } else if (running) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        } else {
            FilledTonalButton(onClick = onBackup) {
                Text(text = stringResource(R.string.solina_backup_now))
            }
        }
    }
}


/** What the smart backup sheet can back up in one run. */
private enum class QuickTarget { APPS, MEDIA, MESSAGES, CONTACTS, SYSTEM }

/**
 * "Back up now" used to fire one generic confirmation for every app and
 * nothing else. This sheet is the honest version: the user picks what goes
 * into the backup, every row shows the estimated size, and each selected
 * item really runs its engine.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickBackupSheet(
    stats: CategoryStats?,
    isRoot: Boolean,
    onBackupApps: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val activity = LocalActivity.current as NeoActivity
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selected by remember {
        mutableStateOf(
            setOf(QuickTarget.APPS, QuickTarget.MEDIA, QuickTarget.MESSAGES, QuickTarget.CONTACTS)
        )
    }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var pendingMedia by remember { mutableStateOf(false) }

    val mediaPermissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO
        )
    } else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasPermission(permissions: List<String>) = permissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted -> if (granted.isNotEmpty() && granted.values.all { it }) pendingMedia = true else result = resources.getString(R.string.solina_no_permission) }

    fun runSelected() {
        val targets = selected
        if (targets.isEmpty() || running) return
        val required = buildList {
            if (QuickTarget.MEDIA in targets) addAll(mediaPermissions.toList())
            if (QuickTarget.CONTACTS in targets) add(Manifest.permission.READ_CONTACTS)
        }
        if (!hasPermission(required)) {
            permissionLauncher.launch(required.toTypedArray())
            return
        }
        running = true
        result = null
        if (QuickTarget.APPS in targets) onBackupApps()
        scope.launch {
            var done = 0
            var failure: String? = null
            withContext(Dispatchers.IO) {
                if (QuickTarget.MEDIA in targets) {
                    SolinaHomeWorker.submit(context, "media") { _, _ -> }.fold(
                        onSuccess = { done++ },
                        onFailure = { failure = solinaErrorText(context, it) }
                    )
                }
                if (QuickTarget.CONTACTS in targets) {
                    SolinaHomeWorker.submit(context, "contacts").fold(
                        onSuccess = { done++ },
                        onFailure = { failure = solinaErrorText(context, it) }
                    )
                }
                if (QuickTarget.SYSTEM in targets) {
                    SolinaHomeWorker.submit(context, "system").fold(
                        onSuccess = { done++ },
                        onFailure = { failure = solinaErrorText(context, it) }
                    )
                }
            }
            if (QuickTarget.MESSAGES in targets) {
                activity.startBatchAction(
                    true,
                    selectedPackageNames = listOf("special.smsmms.json"),
                    selectedModes = listOf(altModeToMode(ALT_MODE_DATA, true))
                )
            }
            withContext(Dispatchers.Main) {
                running = false
                result = failure ?: if (QuickTarget.APPS in targets || QuickTarget.MESSAGES in targets)
                    resources.getString(R.string.solina_queued, done) else resources.getString(
                    R.string.solina_quick_done,
                    done,
                    targets.size
                )
            }
        }
    }

    LaunchedEffect(pendingMedia) {
        if (pendingMedia) {
            pendingMedia = false
            runSelected()
        }
    }

    fun toggle(target: QuickTarget, checked: Boolean) {
        selected = if (checked) selected + target else selected - target
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = Spacing.lg)
                .padding(bottom = Spacing.xl)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Text(
                text = stringResource(R.string.solina_quick_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.solina_quick_hint),
                style = MaterialTheme.typography.bodyMedium
            )
            ExportPrivacy()
            Spacer(Modifier.height(Spacing.sm))

            QuickTargetRow(
                title = stringResource(R.string.solina_cat_apps),
                detail = stats?.let {
                    stringResource(
                        R.string.solina_cat_apps_sub,
                        it.appsCount,
                        formatBytes(context, it.apkTotalBytes)
                    )
                } ?: stringResource(R.string.solina_unknown),
                checked = QuickTarget.APPS in selected,
                enabled = !running,
                onCheckedChange = { toggle(QuickTarget.APPS, it) }
            )
            QuickTargetRow(
                title = stringResource(R.string.solina_cat_media),
                detail = stats?.let {
                    if (it.mediaCount != null && it.mediaBytes != null)
                        stringResource(
                            R.string.solina_cat_media_sub,
                            it.mediaCount,
                            formatBytes(context, it.mediaBytes)
                        )
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                checked = QuickTarget.MEDIA in selected,
                enabled = !running,
                onCheckedChange = { toggle(QuickTarget.MEDIA, it) }
            )
            QuickTargetRow(
                title = stringResource(R.string.solina_cat_messages),
                detail = stats?.let {
                    if (it.smsCount != null)
                        stringResource(
                            R.string.solina_cat_messages_sub,
                            it.smsCount,
                            it.mmsCount ?: 0
                        )
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                checked = QuickTarget.MESSAGES in selected,
                enabled = !running,
                onCheckedChange = { toggle(QuickTarget.MESSAGES, it) }
            )
            QuickTargetRow(
                title = stringResource(R.string.solina_cat_contacts),
                detail = stats?.let {
                    if (it.contactsCount != null)
                        stringResource(R.string.solina_cat_contacts_sub, it.contactsCount)
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                checked = QuickTarget.CONTACTS in selected,
                enabled = !running,
                onCheckedChange = { toggle(QuickTarget.CONTACTS, it) }
            )
            QuickTargetRow(
                title = stringResource(R.string.solina_cat_system),
                detail = stats?.let {
                    pluralStringResource(
                        R.plurals.solina_cat_system_sub,
                        it.systemSpecials.size + 1,
                        it.systemSpecials.size + 1,
                    )
                } ?: stringResource(R.string.solina_unknown),
                checked = QuickTarget.SYSTEM in selected,
                enabled = !running,
                onCheckedChange = { toggle(QuickTarget.SYSTEM, it) }
            )

            Spacer(Modifier.height(Spacing.md))
            if (running) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            result?.let {
                Text(text = it, style = MaterialTheme.typography.bodyMedium)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(R.string.dialogCancel))
                }
                Spacer(Modifier.width(Spacing.sm))
                Button(
                    onClick = { runSelected() },
                    enabled = !running && selected.isNotEmpty()
                ) {
                    Text(text = stringResource(R.string.solina_quick_start))
                }
            }
        }
    }
}

@Composable
private fun QuickTargetRow(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onCheckedChange
            )
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(text = detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}
