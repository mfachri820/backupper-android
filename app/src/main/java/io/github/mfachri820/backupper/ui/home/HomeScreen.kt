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
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.labelRes
import io.github.mfachri820.backupper.ui.navigation.TrashRoute
import io.github.mfachri820.backupper.ui.navigation.TriageRoute
import io.github.mfachri820.backupper.ui.navigation.ViewerRoute

private data class PreviewLink(@StringRes val label: Int, val route: Any)

private val previewLinks = listOf(
    PreviewLink(R.string.screen_triage, TriageRoute),
    PreviewLink(R.string.screen_viewer, ViewerRoute),
)

@Composable
fun HomeScreen(
    onNavigate: (Any) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshStorage()
        onPauseOrDispose { }
    }
    HomeContent(state = state, onNavigate = onNavigate, onOpenKind = onOpenKind)
}

@Composable
private fun HomeContent(state: HomeUiState, onNavigate: (Any) -> Unit, onOpenKind: (FileKind) -> Unit) {
    LazyColumn(
        modifier = Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        }
        item { StorageCard(state, onOpenKind) }
        item {
            SectionCard(title = R.string.home_backup_title) {
                Text(text = stringResource(R.string.home_backup_no_drive), style = MaterialTheme.typography.bodyMedium)
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text(stringResource(R.string.home_backup_now))
                }
            }
        }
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
            SectionCard(title = R.string.home_free_up_title) {
                Text(
                    text = stringResource(R.string.home_free_up_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Text(
                text = stringResource(R.string.home_preview_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        items(previewLinks, key = { it.label }) { link ->
            OutlinedButton(onClick = { onNavigate(link.route) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(link.label))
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
        if (storage != null && state.indexedBytes in 1..storage.usedBytes) {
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
            is ScanState.Done -> pluralStringResource(R.plurals.scan_done, state.indexedFiles, formatCount(state.indexedFiles))
            is ScanState.Failed -> stringResource(R.string.scan_failed, scan.message)
            ScanState.Idle -> null
        }
        if (state.scan is ScanState.Running) LinearProgressIndicator(Modifier.fillMaxWidth())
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
