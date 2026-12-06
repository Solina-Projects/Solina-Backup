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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import com.machiav3lli.backup.ui.compose.icons.Phosphor
import com.machiav3lli.backup.ui.compose.icons.phosphor.AddressBook
import com.machiav3lli.backup.ui.compose.icons.phosphor.ArchiveTray
import com.machiav3lli.backup.ui.compose.icons.phosphor.ChatDots
import com.machiav3lli.backup.ui.compose.icons.phosphor.CheckCircle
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
private enum class OverviewCategory {
    APPS, MEDIA, MESSAGES, CONTACTS, SYSTEM
}

@Composable
fun OverviewPage(
    homeVM: HomeVM = koinNeoViewModel(),
) {
    val context = LocalContext.current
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
    var confirmQuick by remember { mutableStateOf(false) }

    fun refreshStorage() {
        scope.launch(Dispatchers.IO) {
            val volume = currentBackupVolume(context)
            val configured = isBackupDirConfigured()
            withContext(Dispatchers.Main) {
                storage = volume
                storageConfigured = configured
            }
        }
    }

    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            val root = runCatching { isLikeRoot }.getOrNull()
            withContext(Dispatchers.Main) { rootMode = root }
        }
        refreshStorage()
    }

    LaunchedEffect(mainState.packages) {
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
                        context.getString(R.string.solina_backup_location_changed),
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
    val lastBackup = stats?.lastBackupMillis
    val quickTargets = remember(mainState.packages) {
        mainState.packages.filter { it.isInstalled && !it.isSpecial }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Brand/header: the home screen is a control centre, not another app list.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "SOLINA",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.home),
                    style = MaterialTheme.typography.headlineMedium
                )
            }
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = if (isRoot) Phosphor.ShieldCheckered else Phosphor.Warning,
                        contentDescription = null,
                        tint = if (isRoot) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = when (rootMode) {
                            null -> stringResource(R.string.solina_root_checking)
                            true -> stringResource(R.string.solina_mode_root)
                            false -> stringResource(R.string.solina_mode_nonroot)
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Main protection status and last successful backup.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (isRoot) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            shape = MaterialTheme.shapes.extraLarge
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = when (rootMode) {
                                null -> stringResource(R.string.solina_root_checking)
                                true -> stringResource(R.string.solina_root_active)
                                false -> stringResource(R.string.solina_root_inactive)
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = if (lastBackup != null) {
                                stringResource(
                                    R.string.solina_last_backup,
                                    formatBackupDate(lastBackup)
                                )
                            } else {
                                stringResource(R.string.solina_never_backed_up)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = if (isRoot) Phosphor.ShieldCheckered else Phosphor.Warning,
                        contentDescription = null,
                        modifier = Modifier.size(42.dp),
                        tint = if (isRoot) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.tertiary
                    )
                }
                TextButton(
                    onClick = { showRootInfo = true },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(
                        text = stringResource(
                            if (isRoot) R.string.solina_mode_root
                            else R.string.solina_mode_nonroot
                        )
                    )
                }
            }
        }

        // Two primary tasks stay visible without scrolling through category lists.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { confirmQuick = true },
                modifier = Modifier.weight(1.25f).height(54.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Icon(imageVector = Phosphor.Play, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(text = stringResource(R.string.solina_quick_backup))
            }
            OutlinedButton(
                onClick = { openPage(NavItem.Restore) },
                modifier = Modifier.weight(0.9f).height(54.dp),
                shape = MaterialTheme.shapes.large
            ) {
                Icon(
                    imageVector = Phosphor.Clock,
                    contentDescription = null
                )
                Spacer(Modifier.width(7.dp))
                Text(text = stringResource(R.string.restore))
            }
        }

        // At-a-glance data coverage.
        Text(
            text = stringResource(R.string.solina_categories),
            style = MaterialTheme.typography.titleLarge
        )
        val s = stats
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SummaryTile(
                modifier = Modifier.weight(1f),
                icon = Phosphor.ArchiveTray,
                value = s?.appsCount?.toString() ?: "—",
                label = stringResource(R.string.solina_cat_apps)
            )
            SummaryTile(
                modifier = Modifier.weight(1f),
                icon = Phosphor.FolderNotch,
                value = s?.mediaCount?.toString() ?: "—",
                label = stringResource(R.string.solina_cat_media)
            )
            SummaryTile(
                modifier = Modifier.weight(1f),
                icon = Phosphor.AddressBook,
                value = s?.contactsCount?.toString() ?: "—",
                label = stringResource(R.string.solina_cat_contacts)
            )
        }

        // Detailed categories remain available, but are visually secondary to the main actions.
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            CategoryRow(
                icon = Phosphor.ArchiveTray,
                title = stringResource(R.string.solina_cat_apps),
                subtitle = s?.let {
                    stringResource(
                        R.string.solina_cat_apps_sub,
                        it.appsCount,
                        formatBytes(context, it.backupsTotalBytes)
                    )
                } ?: stringResource(R.string.solina_unknown),
                onClick = { openCategory = OverviewCategory.APPS }
            )
            CategoryRow(
                icon = Phosphor.FolderNotch,
                title = stringResource(R.string.solina_cat_media),
                subtitle = s?.let {
                    if (it.mediaCount != null && it.mediaBytes != null)
                        stringResource(
                            R.string.solina_cat_media_sub,
                            it.mediaCount,
                            formatBytes(context, it.mediaBytes)
                        )
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                onClick = { openCategory = OverviewCategory.MEDIA }
            )
            CategoryRow(
                icon = Phosphor.ChatDots,
                title = stringResource(R.string.solina_cat_messages),
                subtitle = s?.let {
                    if (it.smsCount != null)
                        stringResource(
                            R.string.solina_cat_messages_sub,
                            it.smsCount,
                            it.mmsCount ?: 0
                        )
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                onClick = { openCategory = OverviewCategory.MESSAGES }
            )
            CategoryRow(
                icon = Phosphor.AddressBook,
                title = stringResource(R.string.solina_cat_contacts),
                subtitle = s?.let {
                    if (it.contactsCount != null)
                        stringResource(R.string.solina_cat_contacts_sub, it.contactsCount)
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                onClick = { openCategory = OverviewCategory.CONTACTS }
            )
            CategoryRow(
                icon = Phosphor.GearSix,
                title = stringResource(R.string.solina_cat_system),
                subtitle = s?.let {
                    stringResource(R.string.solina_cat_system_sub, it.systemSpecials.size + 1)
                } ?: stringResource(R.string.solina_unknown),
                onClick = { openCategory = OverviewCategory.SYSTEM }
            )
        }

        // Storage is operational context, not a competing primary action.
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Phosphor.HardDrives,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = stringResource(R.string.solina_storage),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { openStorageChooser = true }) {
                        Text(text = stringResource(R.string.solina_storage_choose))
                    }
                }
                val volume = storage
                if (volume != null) {
                    LinearProgressIndicator(
                        progress = { volume.usedFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = volume.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(
                                R.string.solina_storage_free,
                                formatBytes(context, volume.freeBytes),
                                formatBytes(context, volume.totalBytes)
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.solina_unknown),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (!storageConfigured) {
                    Text(
                        text = stringResource(R.string.solina_storage_not_set),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { openPage(NavItem.AppManagement) },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Text(text = stringResource(R.string.solina_open_apps))
        }
    }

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

    if (confirmQuick) BaseDialog(onDismiss = { confirmQuick = false }) {
        ActionsDialogUI(
            titleText = stringResource(R.string.solina_quick_backup),
            messageText = stringResource(
                R.string.solina_quick_backup_confirm,
                quickTargets.size,
                stringResource(
                    if (isRoot) R.string.solina_quick_backup_root
                    else R.string.solina_quick_backup_noroot
                )
            ),
            onDismiss = { confirmQuick = false },
            primaryText = stringResource(R.string.solina_backup_now),
            primaryIcon = Phosphor.Play,
            primaryAction = {
                val mode = altModeToMode(
                    if (isRoot) ALT_MODE_BOTH else ALT_MODE_APK,
                    true
                )
                activity.startBatchAction(
                    true,
                    selectedPackageNames = quickTargets.map { it.packageName },
                    selectedModes = quickTargets.map { mode }
                )
                Toast.makeText(
                    context,
                    context.getString(R.string.solina_backup_started),
                    Toast.LENGTH_SHORT
                ).show()
            }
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
private fun SummaryTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    value: String,
    label: String,
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ModeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        FilledTonalButton(onClick = onClick) { Text(text = text) }
    } else {
        OutlinedButton(onClick = onClick) { Text(text = text) }
    }
}

@Composable
private fun CategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(28.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(
                imageVector = Phosphor.ArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StorageChooserDialog(
    onDismiss: () -> Unit,
    onChoose: (BackupVolume) -> Unit,
) {
    val context = LocalContext.current
    var volumes by remember { mutableStateOf<List<BackupVolume>?>(null) }
    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            val list = listBackupVolumes(context)
            withContext(Dispatchers.Main) { volumes = list }
        }
    }
    BaseDialog(onDismiss = onDismiss) {
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.padding(8.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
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
                            Column(modifier = Modifier.padding(12.dp)) {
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
@Composable
private fun CategoryDialog(
    category: OverviewCategory,
    stats: CategoryStats?,
    isRoot: Boolean,
    onDismiss: () -> Unit,
    onOpenApps: () -> Unit,
) {
    val context = LocalContext.current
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
        result = context.getString(R.string.solina_backup_started)
        toast(context.getString(R.string.solina_backup_started))
    }

    // Media runtime permission (Android 13+): request it when the user
    // taps backup, then run the copy once granted.
    var pendingMediaBackup by remember { mutableStateOf(false) }
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) pendingMediaBackup = true
        else toast(context.getString(R.string.solina_no_permission))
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
        val hasPermission = permissions.any {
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
            val outcome = copyMediaToBackup(context) { copied, total ->
                scope.launch { mediaProgress = Pair(copied, total) }
            }
            withContext(Dispatchers.Main) {
                running = null
                mediaProgress = null
                result = outcome.fold(
                    onSuccess = {
                        context.getString(
                            R.string.solina_backup_done,
                            context.getString(
                                R.string.solina_cat_media_sub,
                                it.count,
                                formatBytes(context, it.bytes)
                            ) + if (it.verified) " · SHA-256 ✓" else ""
                        )
                    },
                    onFailure = {
                        context.getString(
                            R.string.solina_backup_failed,
                            it.message ?: ""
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

    fun runContactsBackup() {
        running = "contacts"
        result = null
        scope.launch(Dispatchers.IO) {
            val outcome = exportContactsVCard(context)
            withContext(Dispatchers.Main) {
                running = null
                result = outcome.fold(
                    onSuccess = {
                        context.getString(
                            R.string.solina_backup_done,
                            context.getString(R.string.solina_cat_contacts_sub, it.count) +
                                (it.sha256?.let { hash -> " · SHA-256 ${hash.take(12)}…" } ?: "")
                        )
                    },
                    onFailure = {
                        context.getString(R.string.solina_backup_failed, it.message ?: "")
                    }
                )
                toast(result ?: "")
            }
        }
    }

    fun runSystemSnapshot() {
        running = "snapshot"
        result = null
        scope.launch(Dispatchers.IO) {
            val outcome = writeSystemSnapshot(context)
            withContext(Dispatchers.Main) {
                running = null
                result = outcome.fold(
                    onSuccess = {
                        context.getString(
                            R.string.solina_backup_done,
                            it.fileName +
                                (it.sha256?.let { hash -> " · SHA-256 ${hash.take(12)}…" } ?: "")
                        )
                    },
                    onFailure = {
                        context.getString(R.string.solina_backup_failed, it.message ?: "")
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

    BaseDialog(onDismiss = onDismiss) {
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.padding(8.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = title, style = MaterialTheme.typography.titleLarge)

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
                            text = stringResource(R.string.solina_cat_apps_hint),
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
                                stringResource(R.string.solina_cat_system_sub, s.callLogCount)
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
                            onClick = { runContactsBackup() },
                            enabled = running == null,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(text = stringResource(R.string.solina_backup_now))
                        }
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
                        Spacer(Modifier.width(8.dp))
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
        Spacer(Modifier.width(8.dp))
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
