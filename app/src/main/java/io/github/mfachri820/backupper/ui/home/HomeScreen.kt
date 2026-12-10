package io.github.mfachri820.backupper.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.storage.ScanState
import io.github.mfachri820.backupper.ui.volume.VolumeSwitcher
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.labelRes
import io.github.mfachri820.backupper.ui.backup.HomeBackupCard
import io.github.mfachri820.backupper.ui.navigation.BackupRoute
import io.github.mfachri820.backupper.ui.navigation.TrashRoute
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.storage.AnalysisStage
import io.github.mfachri820.backupper.ui.importance.descriptionRes
import io.github.mfachri820.backupper.ui.importance.titleRes
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.Alignment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
fun HomeScreen(
    onNavigate: (Any) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    onReview: (FileSource) -> Unit,
    onTriage: (FileSource) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshStorage()
        onPauseOrDispose { }
    }
    HomeContent(
        state = state,
        onNavigate = onNavigate,
        onOpenKind = onOpenKind,
        onReview = onReview,
        onTriage = onTriage,
        onRemoveEmptyFolders = viewModel::removeEmptyFolders,
    )
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    onNavigate: (Any) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    onReview: (FileSource) -> Unit,
    onTriage: (FileSource) -> Unit,
    onRemoveEmptyFolders: () -> Unit,
) {
    var confirmEmpty by remember { mutableStateOf(false) }
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text(stringResource(R.string.empty_folders_title)) },
            text = { Text(pluralStringResource(R.plurals.empty_folders_confirm, state.emptyFolders, state.emptyFolders)) },
            confirmButton = {
                TextButton(onClick = { confirmEmpty = false; onRemoveEmptyFolders() }) { Text(stringResource(R.string.empty_folders_remove)) }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    LazyColumn(
        modifier = Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column {
                Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                VolumeSwitcher(Modifier.padding(top = 4.dp))
                state.driveLabel?.let { drive ->
                    Text(
                        stringResource(R.string.home_drive_note, drive),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { StorageCard(state, onOpenKind) }
        item { HomeBackupCard(onOpenBackup = { onNavigate(BackupRoute) }) }
        if (state.trash.itemCount > 0) {
            item {
                SectionCard(title = R.string.screen_trash) {
                    Text(
                        pluralStringResource(
                            R.plurals.trash_holds,
                            state.trash.itemCount,
                            formatCount(state.trash.itemCount),
                            ByteFormat.format(state.trash.totalBytes),
                        ),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.home_trash_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = { onNavigate(TrashRoute) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.home_open_trash))
                    }
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.home_free_up_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (state.inbox.itemCount > 0) {
            item(key = "inbox") {
                GroupCard(
                    title = stringResource(R.string.inbox_title),
                    description = stringResource(R.string.inbox_desc),
                    count = state.inbox.itemCount,
                    bytes = state.inbox.totalBytes,
                    highlighted = true,
                    onReview = { onReview(FileSource.Inbox) },
                    onTriage = { onTriage(FileSource.Inbox) },
                )
            }
        }
        if (state.groups.isEmpty()) {
            item(key = "no-groups") {
                Text(
                    stringResource(if (state.indexedFiles == 0) R.string.home_free_up_waiting else R.string.home_free_up_nothing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.emptyFolders > 0) {
            item(key = "empty-folders") {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.empty_folders_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                pluralStringResource(R.plurals.empty_folders_count, state.emptyFolders, state.emptyFolders),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { confirmEmpty = true }) { Text(stringResource(R.string.empty_folders_remove)) }
                    }
                }
            }
        }
        items(state.groups, key = { it.group.name }) { g ->
            GroupCard(
                title = stringResource(g.group.titleRes()),
                description = stringResource(g.group.descriptionRes()),
                count = g.itemCount,
                bytes = g.bytesToFree,
                highlighted = false,
                onReview = { onReview(FileSource.Group(g.group)) },
                onTriage = { onTriage(FileSource.Group(g.group)) },
            )
        }
    }
}

@Composable
private fun GroupCard(
    title: String,
    description: String,
    count: Int,
    bytes: Long,
    highlighted: Boolean,
    onReview: () -> Unit,
    onTriage: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (highlighted) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer) else CardDefaults.cardColors(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(ByteFormat.format(bytes), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(pluralStringResource(R.plurals.files_count, count, formatCount(count)), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onReview, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_review))
                }
                Button(onClick = onTriage, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.action_triage))
                }
            }
        }
    }
}

@Composable
private fun StorageCard(state: HomeUiState, onOpenKind: (FileKind) -> Unit) {
    SectionCard(title = R.string.home_storage_title) {
        val storage = state.storage
        if (storage != null && storage.totalBytes > 0) {
            Text(
                stringResource(
                    R.string.storage_used_of_total,
                    ByteFormat.format(storage.usedBytes),
                    ByteFormat.format(storage.totalBytes),
                ),
                style = MaterialTheme.typography.titleLarge,
            )
            LinearProgressIndicator(
                progress = { (storage.usedBytes.toDouble() / storage.totalBytes).toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp)),
                drawStopIndicator = {},
                gapSize = 0.dp,
            )
            Text(
                stringResource(R.string.storage_free, ByteFormat.format(storage.freeBytes)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.kindTotals.forEach { total ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenKind(total.kind) }
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(total.kind.labelRes()), style = MaterialTheme.typography.bodyMedium)
                Text(
                    countAndSize(total.fileCount, total.totalBytes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (state.onPhone && storage != null && state.indexedBytes in 1..storage.usedBytes) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.storage_apps_system), style = MaterialTheme.typography.bodyMedium)
                Text(
                    ByteFormat.format(storage.usedBytes - state.indexedBytes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val scanText = when (val scan = state.scan) {
            is ScanState.Running -> pluralStringResource(R.plurals.scan_running, scan.filesSeen, formatCount(scan.filesSeen))
            is ScanState.Analyzing -> when (scan.stage) {
                AnalysisStage.DUPLICATES -> stringResource(R.string.analyzing_duplicates, formatCount(scan.done), formatCount(scan.total))
                AnalysisStage.PHOTOS -> stringResource(R.string.analyzing_photos, formatCount(scan.done), formatCount(scan.total))
                AnalysisStage.CLASSIFYING -> stringResource(R.string.analyzing_classifying, formatCount(scan.done), formatCount(scan.total))
            }
            is ScanState.Done -> pluralStringResource(R.plurals.scan_done, state.indexedFiles, formatCount(state.indexedFiles))
            is ScanState.Failed -> stringResource(R.string.scan_failed, scan.message)
            ScanState.Idle -> null
        }
        if (state.scan is ScanState.Running || state.scan is ScanState.Analyzing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (scanText != null) {
            Text(scanText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionCard(@StringRes title: Int, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
