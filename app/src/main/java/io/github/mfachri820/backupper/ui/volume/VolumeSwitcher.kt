package io.github.mfachri820.backupper.ui.volume

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.data.ActiveVolumeRepository
import io.github.mfachri820.backupper.data.WorkVolume
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.storage.Volumes
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class VolumeSwitcherState(
    val active: String = Volumes.PRIMARY,
    val drives: List<WorkVolume> = emptyList(),
) {
    val activeDrive: WorkVolume? get() = drives.firstOrNull { it.id == active }
}

@HiltViewModel
class VolumeSwitcherViewModel @Inject constructor(
    private val repository: ActiveVolumeRepository,
) : ViewModel() {
    val state: StateFlow<VolumeSwitcherState> = combine(repository.active, repository.drives, ::VolumeSwitcherState)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            VolumeSwitcherState(repository.active.value, repository.drives.value),
        )

    fun select(volumeId: String) {
        viewModelScope.launch { repository.select(volumeId) }
    }
}

/**
 * "Working on: Phone ▾" — picks the storage that Home, Browse, Explore and the cleanup groups
 * show. Hidden while no drive is plugged in (there is nothing to switch to).
 */
@Composable
fun VolumeSwitcher(modifier: Modifier = Modifier, viewModel: VolumeSwitcherViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.drives.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    val activeName = state.activeDrive?.label ?: stringResource(R.string.volume_phone)

    Box(modifier) {
        AssistChip(
            onClick = { open = true },
            label = { Text(stringResource(R.string.volume_working_on, activeName), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = {
                Icon(
                    painterResource(if (state.activeDrive == null) R.drawable.ic_phone else R.drawable.ic_nav_backup),
                    contentDescription = null,
                )
            },
            trailingIcon = { Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            VolumeItem(
                name = stringResource(R.string.volume_phone),
                detail = null,
                icon = R.drawable.ic_phone,
                selected = state.active == Volumes.PRIMARY,
                onClick = { viewModel.select(Volumes.PRIMARY); open = false },
            )
            state.drives.forEach { drive ->
                VolumeItem(
                    name = drive.label ?: drive.id,
                    detail = if (drive.totalBytes > 0) stringResource(R.string.volume_free, ByteFormat.format(drive.freeBytes)) else null,
                    icon = R.drawable.ic_nav_backup,
                    selected = state.active == drive.id,
                    onClick = { viewModel.select(drive.id); open = false },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = {
                    Text(
                        stringResource(R.string.volume_backup_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = {},
                enabled = false,
            )
        }
    }
}

@Composable
private fun VolumeItem(name: String, detail: String?, icon: Int, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Column {
                Text(name)
                detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        leadingIcon = { RadioButton(selected = selected, onClick = null) },
        trailingIcon = { Icon(painterResource(icon), contentDescription = null) },
        onClick = onClick,
    )
}
