package io.github.mfachri820.backupper.ui.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.backup.BackupNotifications
import io.github.mfachri820.backupper.backup.BackupStatus
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.formatDate

/** Home's always-present Backup card (brief 7.2). */
@Composable
fun HomeBackupCard(onOpenBackup: () -> Unit, viewModel: BackupViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val connected = state.drives.connectedDrive
    val lastBackup = state.drives.drives.mapNotNull { it.drive.lastBackupAt }.maxOrNull()
    val lastText = lastBackup?.let { stringResource(R.string.last_backup, formatDate(it)) } ?: stringResource(R.string.last_backup_never)

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.home_backup_title), style = MaterialTheme.typography.titleMedium)
            when {
                state.status is BackupStatus.Running -> {
                    val p = (state.status as BackupStatus.Running).progress
                    if (p != null && p.totalBytes > 0) {
                        LinearProgressIndicator(progress = { p.doneBytes.toFloat() / p.totalBytes }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = onOpenBackup) { Text(stringResource(R.string.backup_in_progress)) }
                }
                connected == null && state.drives.unpaired.isNotEmpty() -> {
                    Text(stringResource(R.string.home_new_drive), style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = onOpenBackup, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.use_as_backup_drive))
                    }
                }
                connected == null -> {
                    Text(stringResource(R.string.plug_in_ssd) + " · " + lastText, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onOpenBackup) { Text(stringResource(R.string.open_backup)) }
                }
                else -> {
                    Text(connected.drive.label + " · " + lastText, style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = { viewModel.backUpNow(connected.drive.driveId) },
                        enabled = state.pending.itemCount > 0,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    ) {
                        Text(
                            if (state.pending.itemCount == 0) {
                                stringResource(R.string.backup_up_to_date)
                            } else {
                                pluralStringResource(
                                    R.plurals.backup_now_button,
                                    state.pending.itemCount,
                                    formatCount(state.pending.itemCount),
                                    ByteFormat.format(state.pending.totalBytes),
                                    BackupNotifications.formatDuration(state.etaSeconds),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
