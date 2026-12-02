package io.github.mfachri820.backupper.ui.selection

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.SelectionRule
import io.github.mfachri820.backupper.domain.TrayAction

/**
 * Wraps a screen's content with selection chrome: the normal top bar is swapped for the
 * selection bar while selecting, and the Tray actions appear at the bottom. Back exits selection.
 */
@Composable
fun SelectionScaffold(
    selection: SelectionState,
    files: List<FileEntity>,
    onExit: () -> Unit,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onSelectByRule: (SelectionRule) -> Unit,
    onAddToTray: (TrayAction) -> Unit,
    normalTopBar: @Composable () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    var ruleDialog by rememberSaveable { mutableStateOf(false) }
    val selectedBytes = remember(files, selection.selected) {
        if (selection.selected.isEmpty()) 0L else files.sumOf { if (it.id in selection.selected) it.sizeBytes else 0L }
    }

    BackHandler(enabled = selection.active, onBack = onExit)

    Column(Modifier.fillMaxSize()) {
        if (selection.active) {
            SelectionTopBar(
                count = selection.selected.size,
                bytes = selectedBytes,
                onClose = onExit,
                onSelectAll = onSelectAll,
                onInvert = onInvert,
                onSelectByRule = { ruleDialog = true },
            )
        } else {
            normalTopBar()
        }
        content(Modifier.weight(1f))
        if (selection.active) {
            SelectionActionBar(enabled = selection.selected.isNotEmpty(), onAction = onAddToTray)
        }
    }

    if (ruleDialog) {
        SelectByRuleDialog(
            onDismiss = { ruleDialog = false },
            onApply = {
                ruleDialog = false
                onSelectByRule(it)
            },
        )
    }
}
