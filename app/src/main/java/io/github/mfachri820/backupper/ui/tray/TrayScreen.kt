package io.github.mfachri820.backupper.ui.tray

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.TraySummary
import io.github.mfachri820.backupper.data.db.TrayEntry
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.ui.files.FileThumbnail
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.selection.TrayBadge
import io.github.mfachri820.backupper.ui.backup.BackupViewModel
import io.github.mfachri820.backupper.backup.BackupStatus
import androidx.compose.material3.OutlinedButton

@StringRes
fun TrayAction.titleRes(): Int = when (this) {
    TrayAction.DELETE -> R.string.tray_group_delete
    TrayAction.COPY_TO_SSD -> R.string.tray_group_copy
    TrayAction.MOVE_TO_SSD -> R.string.tray_group_move
    TrayAction.LATER -> R.string.tray_group_later
}

@StringRes
fun TrayAction.labelRes(): Int = when (this) {
    TrayAction.DELETE -> R.string.tray_action_delete
    TrayAction.COPY_TO_SSD -> R.string.tray_action_copy
    TrayAction.MOVE_TO_SSD -> R.string.tray_action_move
    TrayAction.LATER -> R.string.tray_action_later
}

/** Tray review (brief 5.1): grouped by action, editable, with Apply at the bottom. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrayScreen(
    onBack: () -> Unit,
    viewModel: TrayViewModel = hiltViewModel(),
    backupViewModel: BackupViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val backup by backupViewModel.uiState.collectAsStateWithLifecycle()
    val drive = backup.drives.connectedDrive
    var confirm by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.screen_tray)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                }
            },
        )
        if (!state.loading && state.summary.isEmpty) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.tray_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                state.groups.forEach { (action, entries) ->
                    item(key = "h:$action") {
                        GroupHeader(action, entries.size, entries.sumOf { it.file.sizeBytes }, onClear = { viewModel.clearGroup(action) })
                    }
                    if (action == TrayAction.COPY_TO_SSD || action == TrayAction.MOVE_TO_SSD) {
                        item(key = "n:$action") { GroupNote(R.string.tray_note_ssd) }
                    }
                    if (action == TrayAction.LATER) {
                        item(key = "n:$action") { GroupNote(R.string.tray_note_later) }
                    }
                    items(entries, key = { it.file.id }) { entry ->
                        TrayRow(
                            entry = entry,
                            onChangeAction = { viewModel.setAction(entry.file.id, it) },
                            onRemove = { viewModel.remove(entry.file.id) },
                        )
                    }
                }
            }
        }
        ApplyBar(
            summary = state.summary,
            applying = state.applying,
            onApply = { confirm = true },
            driveLabel = drive?.drive?.label,
            backupRunning = backup.status is BackupStatus.Running,
            onSendToSsd = { drive?.let { backupViewModel.sendTrayToSsd(it.drive.driveId) } },
        )
    }

    if (confirm) {
        ApplySheet(
            summary = state.summary,
            onDismiss = { confirm = false },
            onConfirm = { permanently ->
                confirm = false
                viewModel.apply(permanently)
            },
        )
    }
}

@Composable
private fun GroupHeader(action: TrayAction, count: Int, bytes: Long, onClear: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrayBadge(action)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Text(stringResource(action.titleRes()), style = MaterialTheme.typography.titleMedium)
            Text(countAndSize(count, bytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onClear) { Text(stringResource(R.string.action_clear_group)) }
    }
}

@Composable
private fun GroupNote(@StringRes text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun TrayRow(entry: TrayEntry, onChangeAction: (TrayAction) -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FileThumbnail(entry.file, Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                ByteFormat.format(entry.file.sizeBytes) + " · " + entry.file.parentPath.ifEmpty { "/" },
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            TextButton(onClick = { menu = true }) { Text(stringResource(R.string.action_change)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                TrayAction.entries.filter { it != entry.trayAction }.forEach { action ->
                    DropdownMenuItem(
                        text = { Text(stringResource(action.labelRes())) },
                        leadingIcon = { TrayBadge(action) },
                        enabled = !(entry.file.isLocked && action.isDestructive),
                        onClick = {
                            menu = false
                            onChangeAction(action)
                        },
                    )
                }
            }
        }
        IconButton(onClick = onRemove) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_remove_from_tray, entry.file.name))
        }
    }
}

@Composable
private fun ApplyBar(
    summary: TraySummary,
    applying: Boolean,
    onApply: () -> Unit,
    driveLabel: String?,
    backupRunning: Boolean,
    onSendToSsd: () -> Unit,
) {
    val deleteCount = summary.countOf(TrayAction.DELETE)
    val ssdCount = summary.countOf(TrayAction.COPY_TO_SSD) + summary.countOf(TrayAction.MOVE_TO_SSD)
    Surface(tonalElevation = 3.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.tray_to_free, ByteFormat.format(summary.bytesToFree)),
                style = MaterialTheme.typography.titleMedium,
            )
            if (ssdCount > 0) {
                OutlinedButton(
                    onClick = onSendToSsd,
                    enabled = driveLabel != null && !backupRunning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        if (driveLabel == null) {
                            stringResource(R.string.tray_ssd_plug_in)
                        } else {
                            pluralStringResource(R.plurals.tray_send_to_drive, ssdCount, formatCount(ssdCount), driveLabel)
                        },
                    )
                }
            }
            Button(
                onClick = onApply,
                enabled = deleteCount > 0 && !applying,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(
                    if (applying) {
                        stringResource(R.string.applying)
                    } else {
                        pluralStringResource(R.plurals.apply_delete_button, deleteCount, formatCount(deleteCount))
                    },
                )
            }
        }
    }
}

/** Confirmation sheet (brief 5.5): counts and sizes per group, optional permanent delete. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApplySheet(summary: TraySummary, onDismiss: () -> Unit, onConfirm: (permanently: Boolean) -> Unit) {
    var permanently by rememberSaveable { mutableStateOf(false) }
    var reallyPermanent by rememberSaveable { mutableStateOf(false) }
    val deleteCount = summary.countOf(TrayAction.DELETE)
    val deleteBytes = summary.bytesOf(TrayAction.DELETE)

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.apply_title), style = MaterialTheme.typography.headlineSmall)
            TrayAction.entries.forEach { action ->
                val count = summary.countOf(action)
                if (count > 0) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TrayBadge(action)
                        Text(stringResource(action.titleRes()), Modifier.weight(1f).padding(start = 12.dp))
                        Text(countAndSize(count, summary.bytesOf(action)), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text(
                if (permanently) {
                    pluralStringResource(R.plurals.apply_explain_permanent, deleteCount, formatCount(deleteCount), ByteFormat.format(deleteBytes))
                } else {
                    pluralStringResource(R.plurals.apply_explain_trash, deleteCount, formatCount(deleteCount), ByteFormat.format(deleteBytes))
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = permanently, onCheckedChange = { permanently = it })
                Text(stringResource(R.string.apply_permanently_option))
            }
            Button(
                onClick = { if (permanently) reallyPermanent = true else onConfirm(false) },
                colors = if (permanently) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(
                    if (permanently) stringResource(R.string.apply_confirm_permanent) else stringResource(R.string.apply_confirm_trash),
                )
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_cancel)) }
        }
    }

    if (reallyPermanent) {
        AlertDialog(
            onDismissRequest = { reallyPermanent = false },
            title = { Text(stringResource(R.string.permanent_title)) },
            text = {
                Text(pluralStringResource(R.plurals.permanent_body, deleteCount, formatCount(deleteCount), ByteFormat.format(deleteBytes)))
            },
            confirmButton = {
                TextButton(onClick = {
                    reallyPermanent = false
                    onConfirm(true)
                }) {
                    Text(stringResource(R.string.permanent_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { reallyPermanent = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
