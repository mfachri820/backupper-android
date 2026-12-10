package io.github.mfachri820.backupper.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.FileKind
import io.github.mfachri820.backupper.domain.FileSource
import io.github.mfachri820.backupper.domain.SmartGroup
import io.github.mfachri820.backupper.storage.AnalysisStage
import io.github.mfachri820.backupper.storage.ScanState
import io.github.mfachri820.backupper.ui.backup.HomeBackupCard
import io.github.mfachri820.backupper.ui.files.countAndSize
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.labelRes
import io.github.mfachri820.backupper.ui.importance.descriptionRes
import io.github.mfachri820.backupper.ui.importance.iconRes
import io.github.mfachri820.backupper.ui.importance.titleRes
import io.github.mfachri820.backupper.ui.navigation.BackupRoute
import io.github.mfachri820.backupper.ui.navigation.TrashRoute
import io.github.mfachri820.backupper.ui.volume.VolumeSwitcher

@Composable
fun HomeScreen(
    onNavigate: (Any) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    onReview: (FileSource) -> Unit,
    onTriage: (FileSource) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        viewModel.refreshStorage()
        onPauseOrDispose { }
    }
    HomeContent(
        state = state,
        onNavigate = onNavigate,
        onOpenKind = onOpenKind,
        onReview = onReview,
        onTriage = onTriage,
        onRemoveEmptyFolders = viewModel::removeEmptyFolders,
    )
}

@Composable
private fun HomeContent(
    state: HomeUiState,
    onNavigate: (Any) -> Unit,
    onOpenKind: (FileKind) -> Unit,
    onReview: (FileSource) -> Unit,
    onTriage: (FileSource) -> Unit,
    onRemoveEmptyFolders: () -> Unit,
) {
    var confirmEmpty by remember { mutableStateOf(false) }
    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text(stringResource(R.string.empty_folders_title)) },
            text = { Text(pluralStringResource(R.plurals.empty_folders_confirm, state.emptyFolders, state.emptyFolders)) },
            confirmButton = {
                TextButton(onClick = { confirmEmpty = false; onRemoveEmptyFolders() }) { Text(stringResource(R.string.empty_folders_remove)) }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    LazyColumn(
        modifier = Modifier.statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                VolumeSwitcher()
                state.driveLabel?.let { drive ->
                    Text(
                        stringResource(R.string.home_drive_note, drive),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { StorageCard(state, onOpenKind) }
        item { HomeBackupCard(onOpenBackup = { onNavigate(BackupRoute) }) }
        if (state.trash.itemCount > 0) {
            item {
                TileRowCard(
                    icon = R.drawable.ic_delete,
                    tint = TileTint.Neutral,
                    title = stringResource(R.string.screen_trash),
                    subtitle = pluralStringResource(
                        R.plurals.trash_holds,
                        state.trash.itemCount,
                        formatCount(state.trash.itemCount),
                        ByteFormat.format(state.trash.totalBytes),
                    ) + "\n" + stringResource(R.string.home_trash_note),
                    onClickLabel = stringResource(R.string.home_open_trash),
                    onClick = { onNavigate(TrashRoute) },
                )
            }
        }
        item {
            Column(Modifier.padding(top = 12.dp)) {
                Text(text = stringResource(R.string.home_free_up_title), style = MaterialTheme.typography.titleLarge)
                val total = state.groups.sumOf { it.bytesToFree }
                if (total > 0) {
                    Text(
                        stringResource(R.string.home_free_up_total, ByteFormat.format(total)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (state.inbox.itemCount > 0) {
            item(key = "inbox") {
                GroupCard(
                    icon = R.drawable.ic_later,
                    tint = TileTint.Accent,
                    title = stringResource(R.string.inbox_title),
                    description = stringResource(R.string.inbox_desc),
                    count = state.inbox.itemCount,
                    bytes = state.inbox.totalBytes,
                    highlighted = true,
                    onReview = { onReview(FileSource.Inbox) },
                    onTriage = { onTriage(FileSource.Inbox) },
                )
            }
        }
        if (state.groups.isEmpty()) {
            item(key = "no-groups") {
                Text(
                    stringResource(if (state.indexedFiles == 0) R.string.home_free_up_waiting else R.string.home_free_up_nothing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(state.groups, key = { it.group.name }) { g ->
            GroupCard(
                icon = g.group.iconRes(),
                tint = g.group.tint(),
                title = stringResource(g.group.titleRes()),
                description = stringResource(g.group.descriptionRes()),
                count = g.itemCount,
                bytes = g.bytesToFree,
                highlighted = false,
                onReview = { onReview(FileSource.Group(g.group)) },
                onTriage = { onTriage(FileSource.Group(g.group)) },
            )
        }
        if (state.emptyFolders > 0) {
            item(key = "empty-folders") {
                TileRowCard(
                    icon = R.drawable.ic_nav_browse,
                    tint = TileTint.Neutral,
                    title = stringResource(R.string.empty_folders_title),
                    subtitle = pluralStringResource(R.plurals.empty_folders_count, state.emptyFolders, state.emptyFolders),
                    onClickLabel = stringResource(R.string.empty_folders_remove),
                    onClick = { confirmEmpty = true },
                    action = {
                        FilledTonalButton(onClick = { confirmEmpty = true }) { Text(stringResource(R.string.empty_folders_remove)) }
                    },
                )
            }
        }
    }
}

/** Colour families for the icon tiles; danger for junk, accent for big items, brand for duplicates. */
private enum class TileTint { Brand, Accent, Danger, Neutral }

private fun SmartGroup.tint(): TileTint = when (this) {
    SmartGroup.DUPLICATES, SmartGroup.SIMILAR, SmartGroup.BACKED_UP -> TileTint.Brand
    SmartGroup.LARGE, SmartGroup.BIG_VIDEOS, SmartGroup.OLD_DOWNLOADS -> TileTint.Accent
    SmartGroup.JUNK_FILES, SmartGroup.LIKELY_JUNK, SmartGroup.APKS, SmartGroup.BLURRY -> TileTint.Danger
    SmartGroup.SCREENSHOTS, SmartGroup.MESSENGER_RECEIVED, SmartGroup.MESSENGER_SENT -> TileTint.Neutral
}

@Composable
private fun TileTint.colors(): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (this) {
        TileTint.Brand -> c.primaryContainer to c.onPrimaryContainer
        TileTint.Accent -> c.tertiaryContainer to c.onTertiaryContainer
        TileTint.Danger -> c.errorContainer to c.onErrorContainer
        TileTint.Neutral -> c.secondaryContainer to c.onSecondaryContainer
    }
}

@Composable
private fun IconTile(@DrawableRes icon: Int, tint: TileTint, size: Int = 48) {
    val (bg, fg) = tint.colors()
    Box(
        Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = fg, modifier = Modifier.size((size / 2).dp))
    }
}

/** A tappable card row: icon tile, title and subtitle, then a chevron or a custom [action]. */
@Composable
private fun TileRowCard(
    @DrawableRes icon: Int,
    tint: TileTint,
    title: String,
    subtitle: String,
    onClickLabel: String,
    onClick: () -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = onClickLabel, onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconTile(icon, tint)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (action != null) {
                action()
            } else {
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Big ring showing how full the storage is. */
@Composable
private fun StorageRing(fraction: Float, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val fill = if (fraction >= 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Box(modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(track, -90f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke))
            drawArc(
                fill, -90f, 360f * fraction.coerceIn(0f, 1f), useCenter = false,
                topLeft = Offset(inset, inset), size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.storage_percent, (fraction * 100).toInt().coerceIn(0, 100)),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(stringResource(R.string.storage_used_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StorageCard(state: HomeUiState, onOpenKind: (FileKind) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val storage = state.storage
            if (storage != null && storage.totalBytes > 0) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    StorageRing((storage.usedBytes.toDouble() / storage.totalBytes).toFloat())
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.home_storage_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            stringResource(R.string.storage_used_of_total, ByteFormat.format(storage.usedBytes), ByteFormat.format(storage.totalBytes)),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            stringResource(R.string.storage_free, ByteFormat.format(storage.freeBytes)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            } else {
                Text(stringResource(R.string.home_storage_title), style = MaterialTheme.typography.titleMedium)
            }

            if (state.kindTotals.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            state.kindTotals.forEach { total ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onOpenKind(total.kind) }
                        .heightIn(min = 40.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(kindColor(total.kind)))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(total.kind.labelRes()), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(
                        countAndSize(total.fileCount, total.totalBytes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.onPhone && storage != null && state.indexedBytes in 1..storage.usedBytes) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.storage_apps_system), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(
                        ByteFormat.format(storage.usedBytes - state.indexedBytes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val scanText = when (val scan = state.scan) {
                is ScanState.Running -> pluralStringResource(R.plurals.scan_running, scan.filesSeen, formatCount(scan.filesSeen))
                is ScanState.Analyzing -> when (scan.stage) {
                    AnalysisStage.DUPLICATES -> stringResource(R.string.analyzing_duplicates, formatCount(scan.done), formatCount(scan.total))
                    AnalysisStage.PHOTOS -> stringResource(R.string.analyzing_photos, formatCount(scan.done), formatCount(scan.total))
                    AnalysisStage.CLASSIFYING -> stringResource(R.string.analyzing_classifying, formatCount(scan.done), formatCount(scan.total))
                }
                is ScanState.Done -> pluralStringResource(R.plurals.scan_done, state.indexedFiles, formatCount(state.indexedFiles))
                is ScanState.Failed -> stringResource(R.string.scan_failed, scan.message)
                ScanState.Idle -> null
            }
            if (state.scan is ScanState.Running || state.scan is ScanState.Analyzing) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)))
            }
            if (scanText != null) {
                Text(scanText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** One colour per kind for the legend dots. */
@Composable
private fun kindColor(kind: FileKind): Color {
    val c = MaterialTheme.colorScheme
    return when (kind.ordinal % 5) {
        0 -> c.primary
        1 -> c.tertiary
        2 -> c.secondary
        3 -> c.error
        else -> c.outline
    }
}

@Composable
private fun GroupCard(
    @DrawableRes icon: Int,
    tint: TileTint,
    title: String,
    description: String,
    count: Int,
    bytes: Long,
    highlighted: Boolean,
    onReview: () -> Unit,
    onTriage: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (highlighted) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        // The whole card opens the list (Review); the button swipes through it (Triage).
        Column(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.action_review), onClick = onReview)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(icon, tint)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(ByteFormat.format(bytes), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pluralStringResource(R.plurals.files_count, count, formatCount(count)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onReview) { Text(stringResource(R.string.action_review)) }
                FilledTonalButton(onClick = onTriage, modifier = Modifier.heightIn(min = 40.dp)) {
                    Icon(painterResource(R.drawable.ic_cards), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.action_triage))
                }
            }
        }
    }
}
