package io.github.mfachri820.backupper.ui.backup

import android.content.Context
import android.media.MediaScannerConnection
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.backup.BackupTarget
import io.github.mfachri820.backupper.backup.DriveRepository
import io.github.mfachri820.backupper.backup.GuardedTarget
import io.github.mfachri820.backupper.backup.RestoreEngine
import io.github.mfachri820.backupper.backup.RestoreItem
import io.github.mfachri820.backupper.backup.TargetEntry
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.UiMessage
import io.github.mfachri820.backupper.data.db.BackupDao
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.storage.Volumes
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.formatDate
import io.github.mfachri820.backupper.ui.navigation.DriveBrowseRoute
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DriveBrowseState(
    val loading: Boolean = true,
    val unavailable: Boolean = false,
    val path: String = "",
    val entries: List<TargetEntry> = emptyList(),
    val selected: Set<String> = emptySet(),
    val restoring: Pair<Int, Int>? = null,
)

/** Browse the backup like a normal folder and restore files or folders (brief 7.4). */
@HiltViewModel
class DriveBrowseViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val drives: DriveRepository,
    private val dao: BackupDao,
    private val scanner: FileScanner,
    private val messages: MessageBus,
    private val strings: Strings,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<DriveBrowseRoute>()
    private val _state = MutableStateFlow(DriveBrowseState(path = route.path))
    val state: StateFlow<DriveBrowseState> = _state
    private var target: BackupTarget? = null
    private var deviceFolder: String = ""

    init {
        viewModelScope.launch {
            drives.refresh()
            val status = drives.state.first().drives.firstOrNull { it.drive.driveId == route.driveId }
            deviceFolder = status?.drive?.deviceFolder.orEmpty()
            target = status?.let { runCatching { drives.targetFor(it) }.getOrNull() }
            if (target == null) _state.update { it.copy(loading = false, unavailable = true) } else load(route.path)
        }
    }

    val root: String get() = GuardedTarget.BACKUP_ROOT

    fun open(name: String) = load(if (_state.value.path.isEmpty()) name else "${_state.value.path}/$name")

    fun up(): Boolean {
        val p = _state.value.path
        if (p == root || !p.contains('/')) return false
        load(p.substringBeforeLast('/'))
        return true
    }

    fun toggle(name: String) = _state.update { s -> s.copy(selected = if (name in s.selected) s.selected - name else s.selected + name) }

    private fun load(path: String) {
        val t = target ?: return
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val entries = withContext(Dispatchers.IO) {
                runCatching { t.list(path) }.getOrDefault(emptyList())
                    .filter { !it.name.startsWith(".") } // hide .backupper metadata and .part files
                    .sortedWith(compareBy<TargetEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
            }
            _state.update { it.copy(loading = false, path = path, entries = entries, selected = emptySet()) }
        }
    }

    /** Restores the selected files and folders (recursively), or the whole folder if nothing is selected. */
    fun restore() {
        val t = target ?: return
        val s = _state.value
        val names = s.selected.ifEmpty { s.entries.map { it.name }.toSet() }
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val out = ArrayList<RestoreItem>()
                fun collect(path: String, entry: TargetEntry) {
                    if (entry.name.startsWith(".")) return
                    if (entry.isDirectory) {
                        runCatching { t.list(path) }.getOrDefault(emptyList()).forEach { collect("$path/${it.name}", it) }
                    } else {
                        out += RestoreItem(path, "", entry.sizeBytes)
                    }
                }
                s.entries.filter { it.name in names }.forEach { collect("${s.path}/${it.name}", it) }
                out
            }.map { item ->
                val m = dao.manifestByDest(route.driveId, item.drivePath)
                item.copy(phonePath = RestoreEngine.phonePathFor(item.drivePath, m?.sourcePath, deviceFolder))
            }
            val root = Volumes.rootOf(Volumes.PRIMARY) ?: return@launch
            val report = RestoreEngine(t, root).restore(items) { done, total -> _state.update { it.copy(restoring = done to total) } }
            _state.update { it.copy(restoring = null, selected = emptySet()) }
            if (report.restoredPaths.isNotEmpty()) MediaScannerConnection.scanFile(context, report.restoredPaths.toTypedArray(), null, null)
            scanner.requestScan()
            messages.post(
                UiMessage(
                    strings.get(R.string.restore_done, report.restored, report.skippedIdentical, report.renamed, report.failures.size),
                ),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveBrowseScreen(onBack: () -> Unit, viewModel: DriveBrowseViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(stringResource(R.string.browse_drive))
                    Text(state.path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                }
            },
            navigationIcon = {
                IconButton(onClick = { if (!viewModel.up()) onBack() }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                }
            },
        )
        when {
            state.unavailable -> Text(stringResource(R.string.drive_not_connected), modifier = Modifier.padding(16.dp))
            state.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> LazyColumn(Modifier.weight(1f)) {
                items(state.entries, key = { it.name }) { e ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { if (e.isDirectory) viewModel.open(e.name) else viewModel.toggle(e.name) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = e.name in state.selected, onCheckedChange = { viewModel.toggle(e.name) })
                        Icon(
                            painterResource(if (e.isDirectory) R.drawable.ic_nav_browse else R.drawable.ic_file),
                            contentDescription = null,
                            modifier = Modifier.padding(end = 12.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(e.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                            if (!e.isDirectory) {
                                Text(
                                    stringResource(R.string.file_size_date, ByteFormat.format(e.sizeBytes), formatDate(e.modifiedAt)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            state.restoring?.let { (done, total) ->
                if (total > 0) LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.restoring, formatCount(done), formatCount(total)), style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = viewModel::restore,
                enabled = !state.unavailable && !state.loading && state.restoring == null && state.entries.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(
                    if (state.selected.isEmpty()) {
                        stringResource(R.string.restore_folder)
                    } else {
                        pluralStringResource(R.plurals.restore_selected, state.selected.size, state.selected.size)
                    },
                )
            }
        }
    }
}
