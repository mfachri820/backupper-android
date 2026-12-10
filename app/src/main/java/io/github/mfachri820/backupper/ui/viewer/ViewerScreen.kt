package io.github.mfachri820.backupper.ui.viewer

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.DecisionRepository
import io.github.mfachri820.backupper.data.FileIndexRepository
import io.github.mfachri820.backupper.data.FileSourceResolver
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.UiMessage
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.data.db.VerdictDao
import io.github.mfachri820.backupper.data.db.VerdictEntity
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.domain.TriageDecision
import io.github.mfachri820.backupper.storage.Volumes
import io.github.mfachri820.backupper.ui.files.FileDetailsDialog
import io.github.mfachri820.backupper.ui.files.FilePreview
import io.github.mfachri820.backupper.ui.files.formatDate
import io.github.mfachri820.backupper.ui.importance.VerdictSummary
import io.github.mfachri820.backupper.ui.navigation.ViewerRoute
import io.github.mfachri820.backupper.ui.selection.TrayBadge
import io.github.mfachri820.backupper.ui.triage.iconRes
import io.github.mfachri820.backupper.ui.triage.labelRes
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ViewerUiState(
    val loading: Boolean = true,
    val files: List<FileEntity> = emptyList(),
    val startIndex: Int = 0,
)

@HiltViewModel
class ViewerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    resolver: FileSourceResolver,
    tray: TrayRepository,
    private val decisions: DecisionRepository,
    private val index: FileIndexRepository,
    private val verdictDao: VerdictDao,
    private val messages: MessageBus,
    private val strings: Strings,
) : ViewModel() {
    private val route = savedStateHandle.toRoute<ViewerRoute>()

    /** Opened from Explore: just for looking, so no triage buttons or cleanup suggestions. */
    val viewOnly: Boolean = FileSource.decode(route.source) is FileSource.Explore
    private val _state = MutableStateFlow(ViewerUiState())
    val state: StateFlow<ViewerUiState> = _state

    val trayActions: StateFlow<Map<Long, TrayAction>> =
        tray.observeActions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        viewModelScope.launch {
            // Snapshot so pages don't jump when a decision removes a file from a live group.
            val files = resolver.observe(FileSource.decode(route.source)).first()
            val start = files.indexOfFirst { it.id == route.startId }.coerceAtLeast(0)
            _state.update { ViewerUiState(loading = false, files = files, startIndex = start) }
        }
    }

    fun verdict(fileId: Long): Flow<VerdictEntity?> = verdictDao.observe(fileId)

    fun decide(file: FileEntity, decision: TriageDecision) {
        viewModelScope.launch {
            val record = decisions.decide(listOf(file.id), decision)
            messages.post(
                UiMessage(
                    text = strings.get(R.string.viewer_decided, strings.get(decision.labelRes()), file.name),
                    actionLabel = strings.get(R.string.action_undo),
                    onAction = { decisions.undo(record) },
                ),
            )
        }
    }

    fun toggleLock(file: FileEntity) {
        viewModelScope.launch {
            index.setLocked(file.id, !file.isLocked)
            _state.update { s -> s.copy(files = s.files.map { if (it.id == file.id) it.copy(isLocked = !file.isLocked) else it }) }
        }
    }
}

/** Full-screen viewer (brief 5.2): swipe between files, triage with the bottom action row (not from Explore). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(onBack: () -> Unit, viewModel: ViewerViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val trayActions by viewModel.trayActions.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showInfo by rememberSaveable { mutableStateOf(false) }

    if (state.loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (state.files.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val pager = rememberPagerState(initialPage = state.startIndex) { state.files.size }
    val file = state.files[pager.currentPage.coerceIn(0, state.files.lastIndex)]
    val verdictFlow = remember(file.id) { viewModel.verdict(file.id) }
    val verdict by verdictFlow.collectAsStateWithLifecycle(initialValue = null)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    Text(
                        stringResource(R.string.file_size_date, ByteFormat.format(file.sizeBytes), formatDate(file.modifiedAt)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                }
            },
            actions = {
                trayActions[file.id]?.let { TrayBadge(it, Modifier.padding(end = 8.dp)) }
                IconButton(onClick = { openWith(context, file) }) {
                    Icon(painterResource(R.drawable.ic_open), contentDescription = stringResource(R.string.action_open_with))
                }
                IconButton(onClick = { showInfo = true }) {
                    Icon(painterResource(R.drawable.ic_info), contentDescription = stringResource(R.string.action_info))
                }
            },
        )
        HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { state.files[it].id }) { page ->
            val f = state.files[page]
            FilePreview(f, playVideo = page == pager.currentPage, videoControls = true, zoomable = true, modifier = Modifier.fillMaxSize())
        }
        if (viewModel.viewOnly) {
            Spacer(Modifier.navigationBarsPadding())
        } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 140.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                VerdictSummary(verdict)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // "Send to SSD" only for phone files; a file already on a drive has nowhere to go.
                listOfNotNull(
                    TriageDecision.KEEP,
                    TriageDecision.DELETE,
                    TriageDecision.LATER,
                    TriageDecision.SSD.takeIf { Volumes.isPhone(file.volumeId) },
                ).forEach { d ->
                    FilledTonalButton(onClick = { viewModel.decide(file, d) }, modifier = Modifier.heightIn(min = 56.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(d.iconRes()), contentDescription = null)
                            Text(stringResource(d.labelRes()), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }

    if (showInfo) {
        FileDetailsDialog(
            file = file,
            onToggleLock = {
                viewModel.toggleLock(file)
                showInfo = false
            },
            onDismiss = { showInfo = false },
        )
    }
}

private fun openWith(context: Context, file: FileEntity) {
    val f = Volumes.fileOf(file.volumeId, file.relativePath) ?: return
    // Drive files are covered by the "drives" root in file_paths.xml; never crash if one isn't.
    val uri = try {
        FileProvider.getUriForFile(context, context.packageName + ".files", f)
    } catch (_: IllegalArgumentException) {
        return
    }
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, file.mimeType ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, null))
    } catch (_: ActivityNotFoundException) {
        // No app can open it; nothing to do.
    }
}
