package io.github.mfachri820.backupper.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.db.DecisionDao
import io.github.mfachri820.backupper.data.db.LearnedPattern
import io.github.mfachri820.backupper.data.db.MatchStats
import io.github.mfachri820.backupper.data.db.VerdictDao
import io.github.mfachri820.backupper.importance.InboxReminderWorker
import io.github.mfachri820.backupper.importance.VerdictSource
import io.github.mfachri820.backupper.importance.jev.JevProgress
import io.github.mfachri820.backupper.importance.jev.JevProtocol
import io.github.mfachri820.backupper.importance.jev.JevRunner
import io.github.mfachri820.backupper.importance.jev.JevSettings
import io.github.mfachri820.backupper.importance.jev.JevSettingsRepository
import io.github.mfachri820.backupper.storage.FileScanner
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.labelRes
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class JevSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: JevSettingsRepository,
    private val runner: JevRunner,
    private val verdictDao: VerdictDao,
    private val decisionDao: DecisionDao,
    private val scanner: FileScanner,
) : ViewModel() {
    val settings: StateFlow<JevSettings> = repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), JevSettings())
    val progress: StateFlow<JevProgress?> = runner.progress
    val stats: StateFlow<MatchStats> = decisionDao.observeStats().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MatchStats(0, 0))
    val learned: StateFlow<List<LearnedPattern>> =
        decisionDao.observeLearnedPatterns().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setEnabled(v: Boolean) = io {
        repo.setEnabled(v)
        if (v) {
            runner.schedule(null)
        } else {
            // Turning Jev off: back to the rules only (brief phase 5 "done when").
            verdictDao.deleteBySource(VerdictSource.JEV)
            scanner.requestScan()
        }
    }

    fun saveKey(key: String) = io {
        repo.setApiKey(key)
        runner.schedule(null)
    }

    fun clearKey() = io { repo.setApiKey(null) }
    fun setBaseUrl(v: String) = io { repo.setBaseUrl(v) }
    fun setModel(v: String) = io { repo.setModel(v) }
    fun setSendFileNames(v: Boolean) = io { repo.setSendFileNames(v) }
    fun setOnlyCharging(v: Boolean) = io { repo.setOnlyWhileCharging(v) }
    fun setOnlyWifi(v: Boolean) = io { repo.setOnlyOnWifi(v) }
    fun setThresholds(t: JevProtocol.Thresholds) = io { repo.setThresholds(t) }
    fun classifyNow() = io { runner.schedule(null) }

    fun setReminder(v: Boolean) = io {
        repo.setWeeklyReminder(v)
        InboxReminderWorker.setEnabled(context, v)
    }

    /** Forget everything learned from my decisions (brief 6.5: resettable). */
    fun resetLearning() = io {
        decisionDao.clear()
        verdictDao.deleteLearned()
        scanner.requestScan()
    }

    private fun io(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

@Composable
fun JevSettingsSection(viewModel: JevSettingsViewModel = hiltViewModel()) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val learned by viewModel.learned.collectAsStateWithLifecycle()
    var explain by rememberSaveable { mutableStateOf(false) }
    var keyText by rememberSaveable { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.jev_section), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.jev_what), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ToggleRow(stringResource(R.string.jev_enable), s.enabled) { on -> if (on) explain = true else viewModel.setEnabled(false) }

        // API key: write-only. We only ever show whether one is saved.
        Text(
            stringResource(if (s.hasKey) R.string.jev_key_saved else R.string.jev_key_missing),
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = keyText,
            onValueChange = { keyText = it },
            label = { Text(stringResource(R.string.jev_key_label)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { viewModel.saveKey(keyText); keyText = "" }, enabled = keyText.isNotBlank()) { Text(stringResource(R.string.action_save)) }
            if (s.hasKey) OutlinedButton(onClick = viewModel::clearKey) { Text(stringResource(R.string.jev_key_remove)) }
        }

        if (s.enabled) {
            ToggleRow(stringResource(R.string.jev_send_names), s.sendFileNames, viewModel::setSendFileNames)
            ToggleRow(stringResource(R.string.jev_only_wifi), s.onlyOnWifi, viewModel::setOnlyWifi)
            ToggleRow(stringResource(R.string.jev_only_charging), s.onlyWhileCharging, viewModel::setOnlyCharging)
            TextSetting(stringResource(R.string.jev_base_url), s.baseUrl, viewModel::setBaseUrl)
            TextSetting(stringResource(R.string.jev_model), s.model, viewModel::setModel)

            Text(stringResource(R.string.jev_thresholds), style = MaterialTheme.typography.labelLarge)
            val t = s.thresholds
            ThresholdSlider(stringResource(R.string.jev_t_junk_safe), t.junkSafeToDelete) { viewModel.setThresholds(t.copy(junkSafeToDelete = it)) }
            ThresholdSlider(stringResource(R.string.jev_t_junk_importance), t.junkMaxImportance) { viewModel.setThresholds(t.copy(junkMaxImportance = it)) }
            ThresholdSlider(stringResource(R.string.jev_t_junk_confidence), t.junkMinConfidence) { viewModel.setThresholds(t.copy(junkMinConfidence = it)) }
            ThresholdSlider(stringResource(R.string.jev_t_keep_importance), t.keepMinImportance) { viewModel.setThresholds(t.copy(keepMinImportance = it)) }
            ThresholdSlider(stringResource(R.string.jev_t_keep_safe), t.keepMaxSafeToDelete) { viewModel.setThresholds(t.copy(keepMaxSafeToDelete = it)) }

            OutlinedButton(onClick = viewModel::classifyNow, enabled = s.hasKey && progress?.running != true) { Text(stringResource(R.string.jev_classify_now)) }
            progress?.let { p ->
                if (p.running && p.total > 0) LinearProgressIndicator(progress = { p.done.toFloat() / p.total }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.jev_progress, formatCount(p.done), formatCount(p.total)), style = MaterialTheme.typography.bodySmall)
                when (p.error) {
                    null -> Unit
                    "key" -> Text(stringResource(R.string.jev_error_key), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    else -> Text(stringResource(R.string.jev_error_some, p.error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Text(stringResource(R.string.learning_section), style = MaterialTheme.typography.labelLarge)
        if (stats.comparable > 0) {
            Text(
                stringResource(R.string.learning_stats, stats.matched * 100 / stats.comparable, formatCount(stats.comparable)),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(stringResource(R.string.learning_no_stats), style = MaterialTheme.typography.bodySmall)
        }
        learned.forEach { p ->
            Text(
                stringResource(R.string.learning_pattern, stringResource(p.kind.labelRes()), p.parentPath.ifEmpty { "/" }, p.kept, p.total),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TextButton(onClick = viewModel::resetLearning) { Text(stringResource(R.string.learning_reset)) }
        ToggleRow(stringResource(R.string.reminder_toggle), s.weeklyReminder, viewModel::setReminder)
    }

    if (explain) {
        AlertDialog(
            onDismissRequest = { explain = false },
            title = { Text(stringResource(R.string.jev_optin_title)) },
            text = { Text(stringResource(R.string.jev_optin_body)) },
            confirmButton = { TextButton(onClick = { explain = false; viewModel.setEnabled(true) }) { Text(stringResource(R.string.jev_optin_confirm)) } },
            dismissButton = { TextButton(onClick = { explain = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun ToggleRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun TextSetting(label: String, value: String, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(value) }
    LaunchedEffect(value) { text = value }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.weight(1f))
        TextButton(onClick = { onSave(text) }, enabled = text != value) { Text(stringResource(R.string.action_save)) }
    }
}

@Composable
private fun ThresholdSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    var v by rememberSaveable(value) { mutableStateOf(value) }
    Column {
        Text("$label: ${(v * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
        Slider(value = v, onValueChange = { v = it }, onValueChangeFinished = { onChange(v) }, valueRange = 0f..1f)
    }
}
