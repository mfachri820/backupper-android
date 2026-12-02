package io.github.mfachri820.backupper.ui.backup

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.backup.BackupMode
import io.github.mfachri820.backupper.backup.BackupNotifications
import io.github.mfachri820.backupper.backup.BackupStatus
import io.github.mfachri820.backupper.backup.ConnectedVolume
import io.github.mfachri820.backupper.backup.DriveStatus
import io.github.mfachri820.backupper.backup.RunOutcome
import io.github.mfachri820.backupper.data.BackupSource
import io.github.mfachri820.backupper.data.db.BackupRunEntity
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.formatDate

/** Backup tab (brief 7 and 8.8): drives, the big button, the run, history and reports. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBrowseDrive: (String) -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pairing by remember { mutableStateOf<ConnectedVolume?>(null) }
    var report by remember { mutableStateOf<BackupRunEntity?>(null) }

    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    val pairLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val volume = pairing ?: return@rememberLauncherForActivityResult
        viewModel.completePairing(volume, result.data?.data)
        pairing = null
    }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun startWithNotifications(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        action()
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.screen_backup)) })
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Running / finished status first.
            when (val st = state.status) {
                is BackupStatus.Running -> item { RunningCard(st, onPause = viewModel::pause, onCancel = viewModel::cancel) }
                is BackupStatus.Finished -> item {
                    FinishedCard(st, onEject = { context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) }, onDismiss = viewModel::dismissResult)
                }
                is BackupStatus.Failed -> item { InfoCard(st.message) }
                BackupStatus.Idle -> Unit
            }

            // New drives.
            items(state.drives.unpaired, key = { "new:" + (it.uuid ?: it.label) }) { v ->
                NewDriveCard(v) {
                    pairing = v
                    pairLauncher.launch(viewModel.pairingIntent(v))
                }
            }

            // Paired drives.
            if (state.drives.drives.isEmpty() && state.drives.unpaired.isEmpty()) {
                item { InfoCard(stringResource(R.string.backup_no_drives)) }
            }
            items(state.drives.drives, key = { it.drive.driveId }) { d ->
                DriveCard(
                    status = d,
                    pendingCount = state.pending.itemCount,
                    pendingBytes = state.pending.totalBytes,
                    etaSeconds = state.etaSeconds,
                    running = state.status is BackupStatus.Running,
                    traySsdCount = state.traySsdCount,
                    traySsdBytes = state.traySsdBytes,
                    onBackUp = { startWithNotifications { viewModel.backUpNow(d.drive.driveId) } },
                    onSendTray = { startWithNotifications { viewModel.sendTrayToSsd(d.drive.driveId) } },
                    onBrowse = { onBrowseDrive(d.drive.driveId) },
                    onForget = { viewModel.forget(d.drive.driveId) },
                )
            }

            item { SourcesCard(state.settings.backupSources, viewModel::toggleSource) }
            item { PlanCard(state.settings.moveOlderThanDays, viewModel::setMoveOlderThanDays) }
            item {
                OptionRow(stringResource(R.string.backup_option_full_verify), state.settings.fullVerify, viewModel::setFullVerify)
            }
            item {
                OptionRow(stringResource(R.string.backup_option_move_to_trash), state.settings.moveToTrash, viewModel::setMoveToTrash)
            }

            if (state.runs.isNotEmpty()) {
                item { Text(stringResource(R.string.backup_history), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                items(state.runs, key = { "run:" + it.id }) { run -> RunRow(run) { report = run } }
            }
        }
    }

    report?.let { r -> ReportDialog(r) { report = null } }
}

@Composable
private fun InfoCard(text: String) {
    Card(Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun NewDriveCard(v: ConnectedVolume, onPair: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.new_drive_detected, v.label, ByteFormat.format(v.totalBytes), ByteFormat.format(v.freeBytes)),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(stringResource(R.string.new_drive_explain), style = MaterialTheme.typography.bodySmall)
            Button(onClick = onPair, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.use_as_backup_drive)) }
        }
    }
}

@Composable
private fun DriveCard(
    status: DriveStatus,
    pendingCount: Int,
    pendingBytes: Long,
    etaSeconds: Long,
    running: Boolean,
    traySsdCount: Int,
    traySsdBytes: Long,
    onBackUp: () -> Unit,
    onSendTray: () -> Unit,
    onBrowse: () -> Unit,
    onForget: () -> Unit,
) {
    var confirmForget by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(status.drive.label, style = MaterialTheme.typography.titleLarge)
            val last = status.drive.lastBackupAt?.let { stringResource(R.string.last_backup, formatDate(it)) } ?: stringResource(R.string.last_backup_never)
            val vol = status.volume
            if (vol == null) {
                Text(stringResource(R.string.plug_in_ssd) + " · " + last, style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    stringResource(R.string.drive_space, ByteFormat.format(vol.freeBytes), ByteFormat.format(vol.totalBytes)) + " · " + last,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(
                    onClick = onBackUp,
                    enabled = !running && pendingCount > 0,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                ) {
                    Text(
                        if (pendingCount == 0) {
                            stringResource(R.string.backup_up_to_date)
                        } else {
                            pluralStringResource(
                                R.plurals.backup_now_button,
                                pendingCount,
                                formatCount(pendingCount),
                                ByteFormat.format(pendingBytes),
                                BackupNotifications.formatDuration(etaSeconds),
                            )
                        },
                    )
                }
                if (traySsdCount > 0) {
                    OutlinedButton(onClick = onSendTray, enabled = !running, modifier = Modifier.fillMaxWidth()) {
                        Text(pluralStringResource(R.plurals.send_tray_to_ssd, traySsdCount, formatCount(traySsdCount), ByteFormat.format(traySsdBytes)))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onBrowse) { Text(stringResource(R.string.browse_drive)) }
                    TextButton(onClick = { confirmForget = true }) { Text(stringResource(R.string.forget_drive)) }
                }
            }
        }
    }
    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text(stringResource(R.string.forget_drive)) },
            text = { Text(stringResource(R.string.forget_drive_body)) },
            confirmButton = { TextButton(onClick = { confirmForget = false; onForget() }) { Text(stringResource(R.string.forget_drive)) } },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun RunningCard(st: BackupStatus.Running, onPause: () -> Unit, onCancel: () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(if (st.mode == BackupMode.MOVE) R.string.moving_to else R.string.copying_to, st.driveLabel),
                style = MaterialTheme.typography.titleMedium,
            )
            val p = st.progress
            if (p == null || p.totalBytes == 0L) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(progress = { p.doneBytes.toFloat() / p.totalBytes }, modifier = Modifier.fillMaxWidth())
                val eta = if (p.bytesPerSecond > 0) BackupNotifications.formatDuration((p.totalBytes - p.doneBytes) / p.bytesPerSecond) else "…"
                Text(
                    stringResource(R.string.run_progress, formatCount(p.doneItems), formatCount(p.totalItems), ByteFormat.format(p.bytesPerSecond) + "/s", eta),
                    style = MaterialTheme.typography.bodyMedium,
                )
                p.currentPath?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.StartEllipsis) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPause, enabled = !st.pausing) { Text(stringResource(if (st.pausing) R.string.pausing else R.string.action_pause)) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    }
}

@Composable
private fun FinishedCard(st: BackupStatus.Finished, onEject: () -> Unit, onDismiss: () -> Unit) {
    val r = st.report
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(outcomeTitle(r.outcome)), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    R.string.report_summary,
                    formatCount(r.copied),
                    ByteFormat.format(r.copiedBytes),
                    formatCount(r.skipped),
                    formatCount(r.verified),
                    formatCount(r.failures.size),
                    ByteFormat.format(r.averageBytesPerSecond) + "/s",
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (r.removedFromPhone > 0) {
                Text(pluralStringResource(R.plurals.removed_from_phone, r.removedFromPhone, formatCount(r.removedFromPhone)), style = MaterialTheme.typography.bodyMedium)
            }
            if (r.outcome == RunOutcome.COMPLETED) {
                Text(stringResource(R.string.safe_to_remove), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onEject) { Text(stringResource(R.string.open_storage_settings)) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    }
}

private fun outcomeTitle(o: RunOutcome?): Int = when (o) {
    RunOutcome.COMPLETED -> R.string.outcome_completed
    RunOutcome.INTERRUPTED -> R.string.notif_backup_paused_reconnect
    RunOutcome.DISK_FULL -> R.string.notif_backup_disk_full
    RunOutcome.PAUSED, RunOutcome.CANCELLED -> R.string.notif_backup_paused
    null -> R.string.outcome_unfinished
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourcesCard(selected: Set<BackupSource>, onToggle: (BackupSource) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.backup_sources), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackupSource.entries.forEach { s ->
                    FilterChip(selected = s in selected, onClick = { onToggle(s) }, label = { Text(stringResource(s.labelRes())) })
                }
            }
            Text(stringResource(R.string.backup_sources_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Plan "keep recent" (brief 7.2): Copy only, or move files older than N days off the phone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanCard(days: Int, onChange: (Int) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                io.github.mfachri820.backupper.data.AppSettings.MOVE_OLDER_CHOICES.forEach { d ->
                    FilterChip(
                        selected = days == d,
                        onClick = { onChange(d) },
                        label = { Text(if (d == 0) stringResource(R.string.plan_copy_only) else pluralStringResource(R.plurals.plan_move_older, d, d)) },
                    )
                }
            }
            Text(
                if (days == 0) stringResource(R.string.plan_copy_explain) else pluralStringResource(R.plurals.plan_move_explain, days, days),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun BackupSource.labelRes(): Int = when (this) {
    BackupSource.CAMERA -> R.string.source_camera
    BackupSource.PICTURES -> R.string.source_pictures
    BackupSource.DOCUMENTS -> R.string.source_documents
    BackupSource.DOWNLOAD -> R.string.source_download
    BackupSource.MOVIES -> R.string.source_movies
    BackupSource.MUSIC -> R.string.source_music
    BackupSource.MESSENGER -> R.string.source_messenger
}

@Composable
private fun OptionRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun RunRow(run: BackupRunEntity, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                formatDate(run.startedAt) + " · " + stringResource(outcomeTitle(run.outcome)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.run_row, formatCount(run.copied), ByteFormat.format(run.copiedBytes), formatCount(run.failed)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReportDialog(run: BackupRunEntity, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
        title = { Text(stringResource(R.string.report_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val speed = if (run.durationMs > 0) run.copiedBytes * 1000 / run.durationMs else 0
                Text(
                    stringResource(
                        R.string.report_summary,
                        formatCount(run.copied),
                        ByteFormat.format(run.copiedBytes),
                        formatCount(run.skipped),
                        formatCount(run.verified),
                        formatCount(run.failed),
                        ByteFormat.format(speed) + "/s",
                    ),
                )
                Text(stringResource(R.string.report_duration, BackupNotifications.formatDuration(run.durationMs / 1000)))
                if (run.removed > 0) Text(pluralStringResource(R.plurals.removed_from_phone, run.removed, formatCount(run.removed)))
                run.failures.lines().filter { it.isNotBlank() }.take(30).forEach { line ->
                    val parts = line.split('\t')
                    Text("• " + parts.getOrElse(0) { "" } + " — " + parts.getOrElse(1) { "" }, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
    )
}
