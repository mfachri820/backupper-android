package io.github.mfachri820.backupper.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.ui.navigation.OnboardingRoute
import io.github.mfachri820.backupper.ui.navigation.TrashRoute
import io.github.mfachri820.backupper.ui.navigation.TrayRoute
import io.github.mfachri820.backupper.ui.navigation.TriageRoute
import io.github.mfachri820.backupper.ui.navigation.ViewerRoute

private data class PreviewLink(@StringRes val label: Int, val route: Any)

private val previewLinks = listOf(
    PreviewLink(R.string.screen_onboarding, OnboardingRoute),
    PreviewLink(R.string.screen_triage, TriageRoute),
    PreviewLink(R.string.screen_viewer, ViewerRoute),
    PreviewLink(R.string.screen_tray, TrayRoute),
    PreviewLink(R.string.screen_trash, TrashRoute),
)

@Composable
fun HomeScreen(
    onNavigate: (Any) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HomeContent(state = state, onNavigate = onNavigate)
}

@Composable
private fun HomeContent(state: HomeUiState, onNavigate: (Any) -> Unit) {
    LazyColumn(
        modifier = Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
            )
        }
        item {
            SectionCard(title = R.string.home_storage_title) {
                Text(
                    text = pluralStringResource(
                        R.plurals.home_indexed_summary,
                        state.indexedFiles,
                        state.indexedFiles,
                        ByteFormat.format(state.indexedBytes),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.home_storage_placeholder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            SectionCard(title = R.string.home_backup_title) {
                Text(
                    text = stringResource(R.string.home_backup_no_drive),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text(stringResource(R.string.home_backup_now))
                }
            }
        }
        item {
            SectionCard(title = R.string.home_free_up_title) {
                Text(
                    text = stringResource(R.string.home_free_up_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Text(
                text = stringResource(R.string.home_preview_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        items(previewLinks, key = { it.label }) { link ->
            OutlinedButton(
                onClick = { onNavigate(link.route) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(link.label))
            }
        }
    }
}

@Composable
private fun SectionCard(
    @StringRes title: Int,
    content: @Composable () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = stringResource(title), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
