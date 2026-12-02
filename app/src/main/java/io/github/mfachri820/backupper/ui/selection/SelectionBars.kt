package io.github.mfachri820.backupper.ui.selection

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.SelectionRule
import io.github.mfachri820.backupper.domain.SelectionRules
import io.github.mfachri820.backupper.domain.TrayAction
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.labelRes

/** Top bar while selecting: live counter "212 selected · 3.8 GB" and bulk tools. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionTopBar(
    count: Int,
    bytes: Long,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onSelectByRule: () -> Unit,
) {
    TopAppBar(
        title = {
            Text(pluralStringResource(R.plurals.selected_count_size, count, formatCount(count), ByteFormat.format(bytes)))
        },
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_exit_selection))
            }
        },
        actions = {
            IconButton(onClick = onSelectAll) {
                Icon(painterResource(R.drawable.ic_select_all), contentDescription = stringResource(R.string.action_select_all))
            }
            IconButton(onClick = onInvert) {
                Icon(painterResource(R.drawable.ic_invert), contentDescription = stringResource(R.string.action_invert))
            }
            IconButton(onClick = onSelectByRule) {
                Icon(painterResource(R.drawable.ic_rule), contentDescription = stringResource(R.string.action_select_by_rule))
            }
        },
    )
}

/** Bottom bar while selecting: stage the selection in the Tray (thumb reach). */
@Composable
fun SelectionActionBar(enabled: Boolean, onAction: (TrayAction) -> Unit) {
    BottomAppBar {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ActionButton(R.drawable.ic_delete, R.string.tray_action_delete, enabled) { onAction(TrayAction.DELETE) }
            ActionButton(R.drawable.ic_nav_backup, R.string.tray_action_copy, enabled) { onAction(TrayAction.COPY_TO_SSD) }
            ActionButton(R.drawable.ic_move, R.string.tray_action_move, enabled) { onAction(TrayAction.MOVE_TO_SSD) }
            ActionButton(R.drawable.ic_later, R.string.tray_action_later, enabled) { onAction(TrayAction.LATER) }
        }
    }
}

@Composable
private fun ActionButton(@DrawableRes icon: Int, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 56.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(icon), contentDescription = null)
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** "Select by rule…" (brief 5.2). Locked files are never selected. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectByRuleDialog(onDismiss: () -> Unit, onApply: (SelectionRule) -> Unit) {
    var minMb by rememberSaveable { mutableStateOf("") }
    var olderDays by rememberSaveable { mutableStateOf("") }
    var extensions by rememberSaveable { mutableStateOf("") }
    var kinds by rememberSaveable { mutableStateOf(listOf<String>()) }

    val rule = SelectionRule(
        minSizeBytes = minMb.toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * 1_000_000).toLong() },
        olderThanDays = olderDays.toIntOrNull()?.takeIf { it > 0 },
        kinds = kinds.map { FileKind.valueOf(it) }.toSet(),
        extensions = SelectionRules.parseExtensions(extensions),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rule_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = minMb,
                    onValueChange = { minMb = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text(stringResource(R.string.rule_larger_than_mb)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = olderDays,
                    onValueChange = { olderDays = it.filter(Char::isDigit) },
                    label = { Text(stringResource(R.string.rule_older_than_days)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = extensions,
                    onValueChange = { extensions = it },
                    label = { Text(stringResource(R.string.rule_extensions)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.rule_kinds), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FileKind.entries.forEach { kind ->
                        val on = kind.name in kinds
                        FilterChip(
                            selected = on,
                            onClick = { kinds = if (on) kinds - kind.name else kinds + kind.name },
                            label = { Text(stringResource(kind.labelRes())) },
                        )
                    }
                }
                Text(
                    stringResource(R.string.rule_locked_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(rule) }, enabled = !rule.isEmpty) { Text(stringResource(R.string.rule_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
