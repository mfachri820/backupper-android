package io.github.mfachri820.backupper.ui.trash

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import io.github.mfachri820.backupper.data.db.TrashItemEntity
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.formatDate
import java.util.concurrent.TimeUnit

/** Trash (brief 5.5): restore or empty; size shown prominently because space isn't free yet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(onBack: () -> Unit, viewModel: TrashViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmEmpty by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.screen_trash)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                }
            },
        )
        Text(
            pluralStringResource(R.plurals.trash_holds, state.total.itemCount, formatCount(state.total.itemCount), ByteFormat.format(state.total.totalBytes)),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Text(
            pluralStringResource(R.plurals.trash_retention_note, state.retentionDays, state.retentionDays),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        if (!state.loading && state.items.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.trash_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(state.items, key = { it.id }) { item ->
                    TrashRow(
                        item = item,
                        retentionDays = state.retentionDays,
                        enabled = !state.busy,
                        onRestore = { viewModel.restore(listOf(item.id)) },
                        onDelete = { confirmDeleteId = item.id },
                    )
                }
            }
        }

        Surface(tonalElevation = 3.dp) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = viewModel::restoreAll,
                    enabled = state.items.isNotEmpty() && !state.busy,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.trash_restore_all)) }
                Button(
                    onClick = { confirmEmpty = true },
                    enabled = state.items.isNotEmpty() && !state.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) { Text(stringResource(R.string.trash_empty_now)) }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text(stringResource(R.string.permanent_title)) },
            text = {
                Text(pluralStringResource(R.plurals.permanent_body, state.total.itemCount, formatCount(state.total.itemCount), ByteFormat.format(state.total.totalBytes)))
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmpty = false
                    viewModel.emptyTrash()
                }) { Text(stringResource(R.string.trash_empty_now), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    confirmDeleteId?.let { id ->
        val item = state.items.firstOrNull { it.id == id }
        AlertDialog(
            onDismissRequest = { confirmDeleteId = null },
            title = { Text(stringResource(R.string.permanent_title)) },
            text = { Text(stringResource(R.string.permanent_one_body, item?.name ?: "")) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteId = null
                    viewModel.deletePermanently(listOf(id))
                }) { Text(stringResource(R.string.permanent_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteId = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun TrashRow(item: TrashItemEntity, retentionDays: Int, enabled: Boolean, onRestore: () -> Unit, onDelete: () -> Unit) {
    val daysLeft = (retentionDays - TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - item.trashedAt)).coerceAtLeast(0)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(item.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.trash_row_detail, ByteFormat.format(item.sizeBytes), item.originalPath.substringBeforeLast('/', "/")),
                maxLines = 1,
                overflow = TextOverflow.StartEllipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.trash_row_dates, formatDate(item.trashedAt)) + " · " +
                    pluralStringResource(R.plurals.days_left, daysLeft.toInt(), daysLeft.toInt()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onRestore, enabled = enabled) { Text(stringResource(R.string.action_restore)) }
        IconButton(onClick = onDelete, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.action_delete_permanently, item.name))
        }
    }
}
