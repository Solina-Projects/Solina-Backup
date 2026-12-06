package com.machiav3lli.backup.ui.pages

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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import com.machiav3lli.backup.R
import com.machiav3lli.backup.ui.compose.icons.Phosphor
import com.machiav3lli.backup.ui.compose.icons.phosphor.AddressBook
import com.machiav3lli.backup.ui.compose.icons.phosphor.ArchiveTray
import com.machiav3lli.backup.ui.compose.icons.phosphor.CaretDown
import com.machiav3lli.backup.ui.compose.icons.phosphor.ChatDots
import com.machiav3lli.backup.ui.compose.icons.phosphor.FolderNotch
import com.machiav3lli.backup.ui.compose.icons.phosphor.GearSix
import com.machiav3lli.backup.ui.compose.icons.phosphor.HardDrives
import com.machiav3lli.backup.ui.compose.icons.phosphor.Play
import com.machiav3lli.backup.ui.compose.icons.phosphor.ShieldCheckered
import com.machiav3lli.backup.ui.compose.icons.phosphor.Warning
import com.machiav3lli.backup.ui.compose.theme.Sizes
import com.machiav3lli.backup.ui.compose.theme.Spacing
import com.machiav3lli.backup.utils.extensions.localizedDigits

/** Backup categories the overview can open. */
internal enum class OverviewCategory {
    APPS, MEDIA, MESSAGES, CONTACTS, SYSTEM
}

/**
 * Everything the overview draws, already measured.
 *
 * Keeping it a plain value object is what makes the screen previewable and
 * screenshot-testable: [OverviewPage] owns the ViewModel, the su check, StatFs
 * and the dialogs, and hands only the numbers to [OverviewContent].
 */
internal data class OverviewUiState(
    val rootMode: Boolean?,
    val lastBackupMillis: Long?,
    val stats: CategoryStats?,
    val volume: BackupVolume?,
    val storageConfigured: Boolean,
) {
    val isRoot: Boolean get() = rootMode == true
}

/**
 * The static half of the Home tab: status card, quick backup, storage bar and
 * the five category rows. No state, no I/O, no dialogs — it only reports taps.
 */
@Composable
internal fun OverviewContent(
    state: OverviewUiState,
    onRootInfo: () -> Unit,
    onQuickBackup: () -> Unit,
    onChooseStorage: () -> Unit,
    onOpenCategory: (OverviewCategory) -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        // ---- status: one sentence plus one link. The old card said the same
        // thing three times (title, mode chips, helper text) and the chips
        // looked like switches, which they were not.
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (state.isRoot) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (state.isRoot) Phosphor.ShieldCheckered else Phosphor.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(Sizes.iconXLarge),
                    tint = if (state.isRoot) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.tertiary
                )
                Spacer(Modifier.width(Spacing.md))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    Text(
                        text = when (state.rootMode) {
                            null -> stringResource(R.string.solina_root_checking)
                            true -> stringResource(R.string.solina_root_active_brief)
                            false -> stringResource(R.string.solina_root_inactive_brief)
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(Spacing.xs))
                    Text(
                        text = state.lastBackupMillis?.let {
                            stringResource(R.string.solina_last_backup, formatBackupDate(it))
                        } ?: stringResource(R.string.solina_never_backed_up),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                TextButton(onClick = onRootInfo) {
                    Text(text = stringResource(R.string.solina_root_why))
                }
            }
        }

        // ---- quick backup: straight into Neo's real batch backup ----
        Button(
            onClick = onQuickBackup,
            modifier = Modifier
                .fillMaxWidth()
                .height(Sizes.primaryButton)
        ) {
            Icon(imageVector = Phosphor.Play, contentDescription = null)
            Spacer(Modifier.width(Spacing.sm))
            Text(text = stringResource(R.string.solina_quick_backup))
        }

        // ---- storage bar + storage choice (real StatFs, real location) ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(Spacing.lg)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Phosphor.HardDrives, contentDescription = null)
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        text = stringResource(R.string.solina_storage),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onChooseStorage) {
                        Text(text = stringResource(R.string.solina_storage_choose))
                    }
                }
                Spacer(Modifier.height(Spacing.sm))
                val volume = state.volume
                if (volume != null) {
                    // The bar fills with what is USED, so the text has to talk
                    // about usage as well: it used to say "free of total" next
                    // to a usage bar, and the two contradicted each other.
                    LinearProgressIndicator(
                        progress = { volume.usedFraction },
                        color = when {
                            volume.usedFraction >= 0.95f -> MaterialTheme.colorScheme.error
                            volume.usedFraction >= 0.85f -> MaterialTheme.colorScheme.tertiary
                            else                          -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = stringResource(
                            R.string.solina_storage_usage,
                            (volume.usedFraction * 100).toInt(),
                            formatBytes(context, volume.freeBytes),
                            formatBytes(context, volume.totalBytes)
                        ).localizedDigits(),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = volume.label,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (!state.storageConfigured) {
                    Spacer(Modifier.height(Spacing.xs))
                    // The text says "tap to choose", so tapping has to do it.
                    Text(
                        text = stringResource(R.string.solina_storage_not_set),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onChooseStorage)
                            .padding(vertical = Spacing.xs)
                    )
                }
            }
        }

        // ---- backup categories (real sizes, real engines) ----
        Text(
            text = stringResource(R.string.solina_categories),
            style = MaterialTheme.typography.titleMedium
        )
        val s = state.stats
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
            onClick = { onOpenCategory(OverviewCategory.APPS) }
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
            onClick = { onOpenCategory(OverviewCategory.MEDIA) }
        )
        CategoryRow(
            icon = Phosphor.ChatDots,
            title = stringResource(R.string.solina_cat_messages),
            subtitle = s?.let {
                if (it.smsCount != null)
                    stringResource(R.string.solina_cat_messages_sub, it.smsCount, it.mmsCount ?: 0)
                else stringResource(R.string.solina_no_permission)
            } ?: stringResource(R.string.solina_unknown),
            onClick = { onOpenCategory(OverviewCategory.MESSAGES) }
        )
        CategoryRow(
            icon = Phosphor.AddressBook,
            title = stringResource(R.string.solina_cat_contacts),
            subtitle = s?.let {
                if (it.contactsCount != null)
                    stringResource(R.string.solina_cat_contacts_sub, it.contactsCount)
                else stringResource(R.string.solina_no_permission)
            } ?: stringResource(R.string.solina_unknown),
            onClick = { onOpenCategory(OverviewCategory.CONTACTS) }
        )
        CategoryRow(
            icon = Phosphor.GearSix,
            title = stringResource(R.string.solina_cat_system),
            subtitle = s?.let {
                pluralStringResource(
                    R.plurals.solina_cat_system_sub,
                    it.systemSpecials.size + 1,
                    it.systemSpecials.size + 1,
                )
            } ?: stringResource(R.string.solina_unknown),
            onClick = { onOpenCategory(OverviewCategory.SYSTEM) }
        )
        // No "open app list" button here: the Apps category row above already
        // opens that list, and a second copy at the bottom was a dead end.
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
            modifier = Modifier.padding(Spacing.lg),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(Sizes.iconLarge),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(text = subtitle, style = MaterialTheme.typography.bodyMedium)
            }
            // A chevron ("this opens something"), not a check mark: the row
            // is a way in, and a tick claimed a confirmation that never happened.
            Icon(
                imageVector = Phosphor.CaretDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(Sizes.iconSmall)
                    .rotate(
                        if (LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else -90f
                    )
            )
        }
    }
}
