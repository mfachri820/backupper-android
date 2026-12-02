package io.github.mfachri820.backupper.ui.files

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.FileLayout
import io.github.mfachri820.backupper.domain.FileSort

/** Top-bar actions: list/grid toggle and a sort menu. */
@Composable
fun SortAndLayoutActions(
    sort: FileSort,
    layout: FileLayout,
    onSortChange: (FileSort) -> Unit,
    onLayoutChange: (FileLayout) -> Unit,
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { onLayoutChange(if (layout == FileLayout.LIST) FileLayout.GRID else FileLayout.LIST) }) {
        if (layout == FileLayout.LIST) {
            Icon(painterResource(R.drawable.ic_grid), contentDescription = stringResource(R.string.action_show_grid))
        } else {
            Icon(painterResource(R.drawable.ic_list), contentDescription = stringResource(R.string.action_show_list))
        }
    }
    Box {
        IconButton(onClick = { menuOpen = true }) {
            Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.action_sort))
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            FileSort.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.labelRes())) },
                    leadingIcon = { RadioButton(selected = option == sort, onClick = null) },
                    onClick = {
                        onSortChange(option)
                        menuOpen = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

fun FileSort.labelRes(): Int = when (this) {
    FileSort.DATE -> R.string.sort_date
    FileSort.SIZE -> R.string.sort_size
    FileSort.NAME -> R.string.sort_name
}
