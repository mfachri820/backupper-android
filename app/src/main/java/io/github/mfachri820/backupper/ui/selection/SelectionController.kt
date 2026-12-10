package io.github.mfachri820.backupper.ui.selection

import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.MessageBus
import io.github.mfachri820.backupper.data.Strings
import io.github.mfachri820.backupper.data.TrayRepository
import io.github.mfachri820.backupper.data.UiMessage
import io.github.mfachri820.backupper.data.db.FileEntity
import io.github.mfachri820.backupper.domain.RangeSelection
import io.github.mfachri820.backupper.domain.RuleCandidate
import io.github.mfachri820.backupper.domain.SelectionRule
import io.github.mfachri820.backupper.domain.SelectionRules
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.ui.files.formatCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SelectionState(
    val active: Boolean = false,
    val selected: Set<Long> = emptySet(),
)

/**
 * Multi-select state for one screen (brief 5.2). Selection is in memory; adding it to the
 * Tray persists the decision and ends selection mode.
 */
class SelectionController(
    private val scope: CoroutineScope,
    private val tray: TrayRepository,
    private val messages: MessageBus,
    private val strings: Strings,
) {
    private val _state = MutableStateFlow(SelectionState())
    val state: StateFlow<SelectionState> = _state.asStateFlow()

    fun activate() = _state.update { it.copy(active = true) }

    fun exit() {
        _state.value = SelectionState()
    }

    fun set(ids: Set<Long>) {
        _state.value = SelectionState(active = true, selected = ids)
    }

    fun toggle(id: Long) = _state.update {
        val next = HashSet(it.selected)
        if (!next.add(id)) next.remove(id)
        SelectionState(active = true, selected = next)
    }

    fun selectAll(ids: List<Long>) = set(ids.toHashSet())

    fun invert(ids: List<Long>) = set(RangeSelection.invert(_state.value.selected, ids))

    fun selectByRule(files: List<FileEntity>, rule: SelectionRule) {
        val candidates = files.map {
            RuleCandidate(it.id, it.sizeBytes, it.modifiedAt, it.kind, it.extension, it.isLocked)
        }
        val matched = SelectionRules.select(candidates, rule, System.currentTimeMillis())
        set(matched)
        messages.post(UiMessage(strings.plural(R.plurals.rule_matched, matched.size, formatCount(matched.size))))
    }

    fun addToTray(action: TrayAction) {
        val ids = _state.value.selected
        if (ids.isEmpty()) return
        scope.launch {
            val result = tray.add(ids, action)
            exit()
            val text = buildString {
                append(strings.plural(R.plurals.added_to_tray, result.added, formatCount(result.added)))
                if (result.skippedLocked > 0) {
                    append(" · ")
                    append(strings.plural(R.plurals.skipped_locked, result.skippedLocked, formatCount(result.skippedLocked)))
                }
                if (result.skippedNotOnPhone > 0) {
                    append(" · ")
                    append(strings.get(R.string.ssd_not_for_drive_files))
                }
            }
            messages.post(UiMessage(text))
        }
    }
}
