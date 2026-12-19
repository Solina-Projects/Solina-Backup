package com.machiav3lli.backup.ui.pages

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.machiav3lli.backup.R
import com.machiav3lli.backup.data.entity.StorageFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ExportPrivacy() {
    val label = runCatching { if (exportPassword() == null) R.string.solina_plain else R.string.solina_private }
        .getOrDefault(R.string.solina_password_required)
    Text(stringResource(label), style = MaterialTheme.typography.bodyMedium,
        color = if (label == R.string.solina_private) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
}

@Composable
internal fun MediaRecovery(enabled: Boolean, refresh: String?) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    var versions by remember { mutableStateOf(emptyList<String>()) }
    var selected by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<MediaPreview?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled, refresh) {
        if (enabled) {
            versions = withContext(Dispatchers.IO) { runCatching { snapshots() }.getOrDefault(emptyList()) }
            selected = versions.firstOrNull().orEmpty()
        }
    }
    LaunchedEffect(selected) {
        preview = null
        message = ""
        if (selected.isNotEmpty()) {
            val previous = versions.getOrNull(versions.indexOf(selected) + 1)
            preview = withContext(Dispatchers.IO) {
                runCatching { previewSnapshot(selected, previous) }.getOrNull()
            }
            if (preview == null) message = resources.getString(R.string.solina_index_error)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && !busy) {
            val version = selected
            busy = true
            message = ""
            scope.launch {
                try {
                    val count = withContext(Dispatchers.IO) {
                        runCatching {
                            val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
                            restoreSnapshot(context, version, StorageFile.fromUri(doc))
                        }.getOrNull()
                    }
                    message = if (count != null) resources.getString(R.string.solina_restored_files, count)
                        else resources.getString(R.string.solina_restore_interrupted)
                } finally { busy = false }
            }
        }
    }
    if (versions.isEmpty()) return
    HorizontalDivider()
    Text(stringResource(R.string.solina_history), style = MaterialTheme.typography.titleMedium)
    fun label(name: String) = name.substringAfter("manifest-").substringBefore(".json").take(19)
    OutlinedButton(onClick = { expanded = true }, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth()) {
        Text(label(selected))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        versions.forEach { version ->
            DropdownMenuItem(text = { Text(label(version)) }, onClick = {
                expanded = false
                preview = null
                selected = version
            })
        }
    }
    preview?.let { info ->
        Text(stringResource(R.string.solina_cat_media_sub, info.count, formatBytes(context, info.bytes)))
        if (info.added >= 0)
            Text(stringResource(R.string.solina_changes, info.added, info.removed))
        Text(info.examples, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.solina_restore_detail))
        Button(onClick = { picker.launch(null) }, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.solina_restore_folder))
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotBlank()) Text(message)
}
