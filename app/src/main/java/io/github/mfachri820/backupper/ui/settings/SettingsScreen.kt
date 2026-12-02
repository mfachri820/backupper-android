package io.github.mfachri820.backupper.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.BuildConfig
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.AppSettings
import io.github.mfachri820.backupper.data.SettingsRepository
import io.github.mfachri820.backupper.domain.KeeperRule
import io.github.mfachri820.backupper.domain.SwipeDirection
import io.github.mfachri820.backupper.domain.TriageDecision
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.ui.triage.labelRes
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: SettingsRepository,
    private val scanner: FileScanner,
) : ViewModel() {
    val settings: StateFlow<AppSettings> =
        repository.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun setTrashRetentionDays(days: Int) = launch { repository.setTrashRetentionDays(days) }
    fun setLargeFileMb(mb: Int) = launch { repository.setLargeFileMb(mb) }
    fun setKeeperRule(rule: KeeperRule) = launch { repository.setKeeperRule(rule) }
    fun setSwipe(direction: SwipeDirection, decision: TriageDecision) = launch { repository.setSwipe(direction, decision) }

    /** Saving keywords re-scores files on the next analysis pass. */
    fun setKeywords(text: String) = launch {
        repository.setKeywords(text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() })
        scanner.requestScan()
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onOpenTrash: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.screen_settings)) })
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- Cleanup ---
            Section(R.string.settings_cleanup_section)
            Text(stringResource(R.string.settings_large_file), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSettings.LARGE_FILE_CHOICES.forEach { mb ->
                    FilterChip(
                        selected = settings.largeFileMb == mb,
                        onClick = { viewModel.setLargeFileMb(mb) },
                        label = { Text(stringResource(R.string.settings_mb, mb)) },
                    )
                }
            }
            Text(stringResource(R.string.settings_keeper_rule), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KeeperRule.entries.forEach { rule ->
                    FilterChip(
                        selected = settings.keeperRule == rule,
                        onClick = { viewModel.setKeeperRule(rule) },
                        label = { Text(stringResource(rule.labelRes())) },
                    )
                }
            }
            KeywordEditor(settings.keywords, onSave = viewModel::setKeywords)

            HorizontalDivider()
            // --- Importance engine: Jev + learning ---
            JevSettingsSection()

            HorizontalDivider()
            // --- Triage gestures ---
            Section(R.string.settings_gestures_section)
            SwipeDirection.entries.forEach { dir ->
                SwipeRow(dir, settings.swipeMapping.decisionFor(dir)) { viewModel.setSwipe(dir, it) }
            }

            HorizontalDivider()
            // --- Trash ---
            Section(R.string.settings_trash_section)
            Text(stringResource(R.string.settings_trash_retention), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppSettings.TRASH_RETENTION_CHOICES.forEach { days ->
                    FilterChip(
                        selected = settings.trashRetentionDays == days,
                        onClick = { viewModel.setTrashRetentionDays(days) },
                        label = { Text(pluralStringResource(R.plurals.days, days, days)) },
                    )
                }
            }
            OutlinedButton(onClick = onOpenTrash) { Text(stringResource(R.string.settings_open_trash)) }

            HorizontalDivider()
            Section(R.string.settings_about)
            Text(
                stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val context = LocalContext.current
            OutlinedButton(onClick = { exportLog(context) }) { Text(stringResource(R.string.settings_export_log)) }
        }
    }
}

@Composable
private fun Section(title: Int) {
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun KeywordEditor(keywords: List<String>, onSave: (String) -> Unit) {
    val joined = keywords.joinToString(", ")
    var text by rememberSaveable { mutableStateOf(joined) }
    LaunchedEffect(joined) { text = joined }
    Text(stringResource(R.string.settings_keywords), style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        minLines = 3,
        modifier = Modifier.fillMaxWidth(),
    )
    TextButton(onClick = { onSave(text) }, enabled = text != joined) { Text(stringResource(R.string.action_save)) }
}

@Composable
private fun SwipeRow(direction: SwipeDirection, decision: TriageDecision, onChange: (TriageDecision) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(direction.labelRes()), modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { open = true }) { Text(stringResource(decision.labelRes())) }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                TriageDecision.entries.forEach { d ->
                    DropdownMenuItem(text = { Text(stringResource(d.labelRes())) }, onClick = {
                        open = false
                        onChange(d)
                    })
                }
            }
        }
    }
}

/** Shares the local rolling log (brief section 8). It never contains the Jev key. */
private fun exportLog(context: android.content.Context) {
    val dir = java.io.File(context.cacheDir, "exports").apply { mkdirs() }
    val file = io.github.mfachri820.backupper.data.AppLog.exportTo(java.io.File(dir, "backupper-log.txt"))
    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun SwipeDirection.labelRes(): Int = when (this) {
    SwipeDirection.LEFT -> R.string.swipe_left
    SwipeDirection.RIGHT -> R.string.swipe_right
    SwipeDirection.UP -> R.string.swipe_up
    SwipeDirection.DOWN -> R.string.swipe_down
}

private fun KeeperRule.labelRes(): Int = when (this) {
    KeeperRule.PREFER_CAMERA -> R.string.keeper_prefer_camera
    KeeperRule.NEWEST -> R.string.keeper_newest
    KeeperRule.OLDEST -> R.string.keeper_oldest
    KeeperRule.HIGHEST_RESOLUTION -> R.string.keeper_resolution
}
