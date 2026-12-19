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
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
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

internal data class OverviewUiState(
    val rootMode: Boolean?,
    val lastBackupMillis: Long?,
    val stats: CategoryStats?,
    val volume: BackupVolume?,
    val storageConfigured: Boolean,
    val exporting: Boolean = false,
    val failedExports: List<OverviewCategory> = emptyList(),
) {
    val isRoot: Boolean get() = rootMode == true
}

@Composable
internal fun OverviewContent(
    state: OverviewUiState,
    onRootInfo: () -> Unit,
    onQuickBackup: () -> Unit,
    onRestore: () -> Unit,
    onChooseStorage: () -> Unit,
    onOpenCategory: (OverviewCategory) -> Unit,
) {
    val context = LocalContext.current
    val stats = state.stats

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        // Brand and page identity.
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
                    text = stringResource(R.string.nav_overview),
                    style = MaterialTheme.typography.headlineMedium
                )
            }
            TextButton(onClick = onRootInfo) {
                Icon(
                    imageVector = if (state.isRoot) Phosphor.ShieldCheckered else Phosphor.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(Sizes.icon),
                    tint = if (state.isRoot) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.tertiary
                )
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    text = when (state.rootMode) {
                        null -> stringResource(R.string.solina_root_checking)
                        true -> stringResource(R.string.solina_mode_root)
                        false -> stringResource(R.string.solina_mode_nonroot)
                    }
                )
            }
        }

        // Protection status and last successful backup.
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                containerColor = if (state.isRoot) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
        ) {
            Row(
                modifier = Modifier.padding(Spacing.lg),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs)
                ) {
                    Text(
                        text = when (state.rootMode) {
                            null -> stringResource(R.string.solina_root_checking)
                            true -> stringResource(R.string.solina_root_active_brief)
                            false -> stringResource(R.string.solina_root_inactive_brief)
                        },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = state.lastBackupMillis?.let {
                            stringResource(R.string.solina_last_backup, formatBackupDate(it))
                        } ?: stringResource(if (stats == null) R.string.solina_unknown else R.string.solina_never_backed_up),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = if (state.isRoot) Phosphor.ShieldCheckered else Phosphor.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(Sizes.iconXLarge),
                    tint = if (state.isRoot) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.tertiary
                )
            }
        }

        if (state.exporting) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        state.failedExports.forEach { category ->
            val title = stringResource(when (category) {
                OverviewCategory.MEDIA -> R.string.solina_cat_media
                OverviewCategory.CONTACTS -> R.string.solina_cat_contacts
                else -> R.string.solina_cat_system
            })
            OutlinedButton(onClick = { onOpenCategory(category) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.solina_backup_failed, title), color = MaterialTheme.colorScheme.error)
            }
        }

        // Primary actions: backup and restore, with equal visual priority.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Button(
                onClick = onQuickBackup,
                modifier = Modifier.weight(1.15f).height(Sizes.primaryButton),
                shape = MaterialTheme.shapes.large
            ) {
                Icon(imageVector = Phosphor.Play, contentDescription = null)
                Spacer(Modifier.width(Spacing.xs))
                Text(text = stringResource(R.string.solina_quick_backup))
            }
            OutlinedButton(
                onClick = onRestore,
                modifier = Modifier.weight(0.85f).height(Sizes.primaryButton),
                shape = MaterialTheme.shapes.large
            ) {
                Text(text = stringResource(R.string.restore))
            }
        }

        // Compact data coverage overview.
        Text(
            text = stringResource(R.string.solina_categories),
            style = MaterialTheme.typography.titleLarge
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            SummaryTile(
                modifier = Modifier.weight(1f),
                icon = Phosphor.ArchiveTray,
                value = stats?.appsCount?.toString()?.localizedDigits() ?: "—",
                label = stringResource(R.string.solina_cat_apps)
            )
            SummaryTile(
                modifier = Modifier.weight(1f),
                icon = Phosphor.FolderNotch,
                value = stats?.mediaCount?.toString()?.localizedDigits() ?: "—",
                label = stringResource(R.string.solina_cat_media)
            )
            SummaryTile(
                modifier = Modifier.weight(1f),
                icon = Phosphor.AddressBook,
                value = stats?.contactsCount?.toString()?.localizedDigits() ?: "—",
                label = stringResource(R.string.solina_cat_contacts)
            )
        }

        // Detailed categories remain one tap away, but are secondary to the main tasks.
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            CategoryRow(
                icon = Phosphor.ArchiveTray,
                title = stringResource(R.string.solina_cat_apps),
                subtitle = stats?.let {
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
                subtitle = stats?.let {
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
                subtitle = stats?.let {
                    if (it.smsCount != null)
                        stringResource(R.string.solina_cat_messages_sub, it.smsCount, it.mmsCount ?: 0)
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                onClick = { onOpenCategory(OverviewCategory.MESSAGES) }
            )
            CategoryRow(
                icon = Phosphor.AddressBook,
                title = stringResource(R.string.solina_cat_contacts),
                subtitle = stats?.let {
                    if (it.contactsCount != null)
                        stringResource(R.string.solina_cat_contacts_sub, it.contactsCount)
                    else stringResource(R.string.solina_no_permission)
                } ?: stringResource(R.string.solina_unknown),
                onClick = { onOpenCategory(OverviewCategory.CONTACTS) }
            )
            CategoryRow(
                icon = Phosphor.GearSix,
                title = stringResource(R.string.solina_cat_system),
                subtitle = stats?.let {
                    pluralStringResource(
                        R.plurals.solina_cat_system_sub,
                        it.systemSpecials.size + 1,
                        it.systemSpecials.size + 1,
                    )
                } ?: stringResource(R.string.solina_unknown),
                onClick = { onOpenCategory(OverviewCategory.SYSTEM) }
            )
        }

        // Storage status is kept below content coverage, not competing with the main actions.
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        ) {
            Column(
                modifier = Modifier.padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Phosphor.HardDrives,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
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
                val volume = state.volume
                if (volume != null) {
                    LinearProgressIndicator(
                        progress = { volume.usedFraction },
                        color = when {
                            volume.usedFraction >= 0.95f -> MaterialTheme.colorScheme.error
                            volume.usedFraction >= 0.85f -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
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
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = stringResource(R.string.solina_unknown),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (!state.storageConfigured) {
                    Text(
                        text = stringResource(R.string.solina_storage_not_set),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.clickable(onClick = onChooseStorage)
                    )
                }
            }
        }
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
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(Sizes.icon)
            )
            Text(text = value, style = MaterialTheme.typography.headlineSmall)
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
private fun CategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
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
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = Phosphor.CaretDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(Sizes.iconSmall)
                    .rotate(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 90f else -90f)
            )
        }
    }
}
