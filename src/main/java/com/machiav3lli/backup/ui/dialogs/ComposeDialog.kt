package com.machiav3lli.backup.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.machiav3lli.backup.R
import com.machiav3lli.backup.data.dbs.entity.PackageInfo
import com.machiav3lli.backup.ui.compose.component.DialogNegativeButton
import com.machiav3lli.backup.ui.compose.component.DialogPositiveButton
import com.machiav3lli.backup.ui.compose.icons.Phosphor
import com.machiav3lli.backup.ui.compose.icons.phosphor.ArchiveTray
import com.machiav3lli.backup.ui.compose.icons.phosphor.ClockCounterClockwise
import com.machiav3lli.backup.ui.compose.theme.Sizes
import com.machiav3lli.backup.ui.compose.theme.Spacing

/**
 * The one dialog container of the app.
 *
 * It is a Material 3 [BasicAlertDialog], so the container, its shape and its
 * tonal surface come from the theme instead of from a hand-rolled Card. The
 * width is owned here: 92% of the window on a phone, capped at a comfortable
 * reading column on tablets, instead of the platform's arbitrary default.
 * Dialog content must therefore be *content only* — a Card inside would be a
 * card inside a card.
 */
@Composable
fun BaseDialog(
    onDismiss: () -> Unit,
    dialogUI: @Composable () -> Unit,
) {
    BasicAlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.92f)
            .widthIn(max = Sizes.contentMaxWidth),
    ) {
        // BasicAlertDialog draws no container of its own: without this Surface
        // the content floats directly on the dimmed scrim.
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            dialogUI()
        }
    }
}

@Composable
fun ActionsDialogUI(
    titleText: String,
    messageText: String,
    onDismiss: () -> Unit,
    primaryText: String,
    primaryIcon: ImageVector? = null,
    primaryAction: () -> Unit = {},
    secondaryText: String = "",
    secondaryAction: (() -> Unit)? = null,
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier.padding(horizontal = Spacing.xl, vertical = Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)
    ) {
        Text(text = titleText, style = MaterialTheme.typography.titleLarge)
        Column(
            modifier = Modifier
                .verticalScroll(scrollState)
                .fillMaxWidth()
                .weight(1f, false)
        ) {
            Text(
                modifier = Modifier.fillMaxWidth(),
                text = messageText,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.sm),
        ) {
            DialogNegativeButton(
                text = stringResource(id = R.string.dialogCancel),
                onClick = onDismiss
            )
            Spacer(Modifier.weight(1f))
            if (secondaryAction != null && secondaryText.isNotEmpty()) {
                DialogNegativeButton(
                    text = secondaryText,
                ) {
                    secondaryAction()
                    onDismiss()
                }
                Spacer(Modifier.requiredWidth(Spacing.sm))
            }
            DialogPositiveButton(text = primaryText, icon = primaryIcon) {
                primaryAction()
                onDismiss()
            }
        }
    }
}

@Composable
fun BatchActionDialogUI(
    backupBoolean: Boolean,
    selectedPackageInfos: List<PackageInfo>,
    selectedApk: Map<String, Int>,
    selectedData: Map<String, Int>,
    onDismiss: () -> Unit,
    primaryAction: () -> Unit = {},
) {
    val message = StringBuilder()
    selectedPackageInfos.forEach { pi ->
        message.append(pi.packageLabel)
        message.append(
            ": ${
                stringResource(
                    id = when {
                        selectedApk[pi.packageName] != null && selectedData[pi.packageName] != null -> R.string.handleBoth
                        selectedApk[pi.packageName] != null                                         -> R.string.handleApk
                        selectedData[pi.packageName] != null                                        -> R.string.handleData
                        else                                                                        -> R.string.errorDialogTitle
                    }
                )
            }\n"
        )
    }

    ActionsDialogUI(
        titleText = stringResource(
            id = if (backupBoolean) R.string.backupConfirmation
            else R.string.restoreConfirmation
        ),
        messageText = message.toString().trim { it <= ' ' },
        onDismiss = onDismiss,
        primaryText = stringResource(
            id = if (backupBoolean) R.string.backup
            else R.string.restore
        ),
        primaryIcon = if (backupBoolean) Phosphor.ArchiveTray
        else Phosphor.ClockCounterClockwise,
        primaryAction = primaryAction,
    )
}
