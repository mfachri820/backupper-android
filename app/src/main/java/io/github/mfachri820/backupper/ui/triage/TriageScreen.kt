package io.github.mfachri820.backupper.ui.triage

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mfachri820.backupper.R
import io.github.mfachri820.backupper.domain.ByteFormat
import io.github.mfachri820.backupper.domain.SwipeDirection
import io.github.mfachri820.backupper.domain.SwipeMapping
import io.github.mfachri820.backupper.domain.TriageDecision
import io.github.mfachri820.backupper.ui.files.FilePreview
import io.github.mfachri820.backupper.ui.files.FileThumbnail
import io.github.mfachri820.backupper.ui.files.formatCount
import io.github.mfachri820.backupper.ui.files.formatDate
import io.github.mfachri820.backupper.ui.importance.VerdictSummary
import kotlin.math.abs
import kotlinx.coroutines.launch

@StringRes
fun TriageDecision.labelRes(): Int = when (this) {
    TriageDecision.KEEP -> R.string.decision_keep
    TriageDecision.DELETE -> R.string.decision_delete
    TriageDecision.SSD -> R.string.decision_ssd
    TriageDecision.LATER -> R.string.decision_later
}

@DrawableRes
fun TriageDecision.iconRes(): Int = when (this) {
    TriageDecision.KEEP -> R.drawable.ic_check
    TriageDecision.DELETE -> R.drawable.ic_delete
    TriageDecision.SSD -> R.drawable.ic_nav_backup
    TriageDecision.LATER -> R.drawable.ic_later
}

/** Swipe-card triage (brief 5.3). Every gesture has an equivalent button. */
@Composable
fun TriageScreen(
    onClose: () -> Unit,
    onOpenTray: () -> Unit,
    viewModel: TriageViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Header(state, onClose = onClose, onUndo = viewModel::undo)
        when {
            state.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            state.finished -> Summary(state, onApply = onOpenTray, onLeave = onClose, onUndo = viewModel::undo)
            else -> {
                CardStack(
                    state = state,
                    onDecide = viewModel::decide,
                    onToggleKeeper = viewModel::toggleKeeper,
                    modifier = Modifier.weight(1f),
                )
                DecisionButtons(state.mapping, ssdAllowed = state.ssdAllowed, onDecide = viewModel::decide)
            }
        }
    }
}

@Composable
private fun Header(state: TriageUiState, onClose: () -> Unit, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(
                    R.string.triage_position,
                    formatCount(minOf(state.index + 1, state.items.size)),
                    formatCount(state.items.size),
                ),
                style = MaterialTheme.typography.titleMedium,
            )
            if (state.bytesMarked > 0) {
                Text(
                    stringResource(R.string.triage_marked_short, ByteFormat.format(state.bytesMarked)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                )
            }
        }
        IconButton(onClick = onUndo, enabled = state.canUndo) {
            Icon(painterResource(R.drawable.ic_undo), contentDescription = stringResource(R.string.action_undo))
        }
    }
    if (state.items.isNotEmpty()) {
        LinearProgressIndicator(
            progress = { state.index.toFloat() / state.items.size },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
            drawStopIndicator = {},
            gapSize = 0.dp,
        )
    }
}

/** Each decision has its own colour, used for the drag border, the stamp and its button. */
@Composable
private fun TriageDecision.colors(): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    return when (this) {
        TriageDecision.KEEP -> c.primaryContainer to c.onPrimaryContainer
        TriageDecision.DELETE -> c.errorContainer to c.onErrorContainer
        TriageDecision.SSD -> c.tertiaryContainer to c.onTertiaryContainer
        TriageDecision.LATER -> c.secondaryContainer to c.onSecondaryContainer
    }
}

@Composable
private fun TriageDecision.strongColor(): Color {
    val c = MaterialTheme.colorScheme
    return when (this) {
        TriageDecision.KEEP -> c.primary
        TriageDecision.DELETE -> c.error
        TriageDecision.SSD -> c.tertiary
        TriageDecision.LATER -> c.secondary
    }
}

/** The big label that appears on the card while it is dragged towards a decision. */
@Composable
private fun DecisionStamp(decision: TriageDecision, modifier: Modifier = Modifier) {
    val (bg, fg) = decision.colors()
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(2.dp, decision.strongColor(), RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(decision.iconRes()), contentDescription = null, tint = fg)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(decision.labelRes()), style = MaterialTheme.typography.titleLarge, color = fg)
    }
}

/** Small rounded label on the card ("Backed up", "3 copies"). */
@Composable
private fun InfoPill(text: String, container: Color, content: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = content,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun CardStack(
    state: TriageUiState,
    onDecide: (TriageDecision) -> Unit,
    onToggleKeeper: (Long) -> Unit,
    modifier: Modifier,
) {
    val current = state.current ?: return
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val offset = remember(state.index) { Animatable(Offset.Zero, Offset.VectorConverter) }

    BoxWithConstraints(modifier.fillMaxWidth().padding(16.dp)) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val heightPx = with(LocalDensity.current) { maxHeight.toPx() }
        val thresholdX = widthPx * 0.28f
        val thresholdY = heightPx * 0.18f

        // One keyed loop for both cards: each card keeps its own state (image, video player, scroll)
        // for its own position. When a decision advances the index, the card that was "next" moves
        // into the front slot with its preview already loaded. Without the key, the front card
        // was reused for the new file and could keep showing the previous file's preview.
        listOfNotNull(
            state.next?.let { state.index + 1 to it },
            state.index to current,
        ).forEach { (position, item) ->
            key(position) {
                if (position != state.index) {
                    TriageCard(item, null, 0, playVideo = false, onToggleKeeper = {}, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 0.95f; scaleY = 0.95f; alpha = 0.6f })
                } else {
                    FrontCard(
                        state = state,
                        item = item,
                        offset = offset,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        thresholdX = thresholdX,
                        thresholdY = thresholdY,
                        onDecide = { direction ->
                            val decision = state.mapping.decisionFor(direction)
                            if (decision == TriageDecision.SSD && !state.ssdAllowed) {
                                // Already on a drive: nothing to send; the card springs back.
                                scope.launch { offset.animateTo(Offset.Zero, tween(180)) }
                            } else {
                                scope.launch {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val target = when (direction) {
                                        SwipeDirection.LEFT -> Offset(-widthPx * 1.5f, offset.value.y)
                                        SwipeDirection.RIGHT -> Offset(widthPx * 1.5f, offset.value.y)
                                        SwipeDirection.UP -> Offset(offset.value.x, -heightPx * 1.5f)
                                        SwipeDirection.DOWN -> Offset(offset.value.x, heightPx * 1.5f)
                                    }
                                    offset.animateTo(target, tween(160))
                                    onDecide(decision)
                                }
                            }
                        },
                        onToggleKeeper = onToggleKeeper,
                    )
                }
            }
        }
    }
}

@Composable
private fun FrontCard(
    state: TriageUiState,
    item: TriageItem,
    offset: Animatable<Offset, AnimationVector2D>,
    widthPx: Float,
    heightPx: Float,
    thresholdX: Float,
    thresholdY: Float,
    onDecide: (SwipeDirection) -> Unit,
    onToggleKeeper: (Long) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val dragDirection = directionOf(offset.value, thresholdX, thresholdY)
    TriageCard(
        item = item,
        verdict = state.verdict,
        duplicateCount = state.duplicateCount,
        backedUp = item.files.all { it.id in state.backedUp },
        playVideo = true,
        onToggleKeeper = onToggleKeeper,
        hint = dragDirection?.let { state.mapping.decisionFor(it) },
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = offset.value.x
                translationY = offset.value.y
                rotationZ = (offset.value.x / widthPx) * 12f
            }
            .pointerInput(state.index) {
                detectDragGestures(
                    onDrag = { change, amount ->
                        change.consume()
                        scope.launch { offset.snapTo(offset.value + amount) }
                    },
                    onDragEnd = {
                        val direction = directionOf(offset.value, thresholdX, thresholdY)
                        if (direction == null) {
                            scope.launch { offset.animateTo(Offset.Zero, tween(180)) }
                        } else {
                            onDecide(direction)
                        }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(Offset.Zero, tween(180)) } },
                )
            },
    )
}

private fun directionOf(o: Offset, tx: Float, ty: Float): SwipeDirection? = when {
    abs(o.x) >= abs(o.y) && o.x <= -tx -> SwipeDirection.LEFT
    abs(o.x) >= abs(o.y) && o.x >= tx -> SwipeDirection.RIGHT
    abs(o.y) > abs(o.x) && o.y <= -ty -> SwipeDirection.UP
    abs(o.y) > abs(o.x) && o.y >= ty -> SwipeDirection.DOWN
    else -> null
}

@Composable
private fun TriageCard(
    item: TriageItem,
    verdict: io.github.mfachri820.backupper.data.db.VerdictEntity?,
    duplicateCount: Int,
    playVideo: Boolean,
    onToggleKeeper: (Long) -> Unit,
    modifier: Modifier = Modifier,
    hint: TriageDecision? = null,
    backedUp: Boolean = false,
) {
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = hint?.let { BorderStroke(4.dp, it.strongColor()) },
    ) {
        when (item) {
            is TriageItem.Single -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    FilePreview(item.file, playVideo = playVideo, modifier = Modifier.fillMaxSize())
                    if (hint != null) DecisionStamp(hint, Modifier.align(Alignment.TopCenter).padding(top = 20.dp))
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(item.file.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                    Text(
                        stringResource(R.string.file_size_date, ByteFormat.format(item.file.sizeBytes), formatDate(item.file.modifiedAt)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painterResource(R.drawable.ic_nav_browse),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            item.file.parentPath.ifEmpty { "/" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.StartEllipsis,
                        )
                    }
                    if (backedUp || duplicateCount > 0) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                            if (backedUp) {
                                InfoPill(stringResource(R.string.backed_up), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            if (duplicateCount > 0) {
                                InfoPill(
                                    pluralStringResource(R.plurals.duplicate_count, duplicateCount, duplicateCount),
                                    MaterialTheme.colorScheme.tertiaryContainer,
                                    MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                    }
                    VerdictSummary(verdict)
                }
            }
            is TriageItem.Group -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hint != null) DecisionStamp(hint, Modifier.align(Alignment.CenterHorizontally))
                Text(
                    pluralStringResource(R.plurals.group_card_title, item.files.size, item.files.size, ByteFormat.format(item.files.first().sizeBytes)),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(stringResource(R.string.group_card_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilePreview(item.files.first(), playVideo = false, modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(item.files, key = { it.id }) { f ->
                        val kept = f.id in item.keepers
                        Column(
                            Modifier
                                .size(width = 120.dp, height = 150.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (kept) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer)
                                .border(3.dp, if (kept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, RoundedCornerShape(16.dp))
                                .clickable(onClickLabel = stringResource(R.string.action_toggle_keeper)) { onToggleKeeper(f.id) }
                                .padding(6.dp),
                        ) {
                            FileThumbnail(f, Modifier.fillMaxWidth().aspectRatio(1.4f))
                            Text(
                                stringResource(if (kept) R.string.keeper_keep else R.string.keeper_delete),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (kept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                            Text(f.parentPath, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.StartEllipsis)
                        }
                    }
                }
            }
        }
    }
}

/** One-handed round buttons, ordered ← ↓ ↑ → and labelled with the current gesture mapping. */
@Composable
private fun DecisionButtons(mapping: SwipeMapping, ssdAllowed: Boolean, onDecide: (TriageDecision) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        listOf(SwipeDirection.LEFT, SwipeDirection.DOWN, SwipeDirection.UP, SwipeDirection.RIGHT).forEach { dir ->
            val decision = mapping.decisionFor(dir)
            val enabled = decision != TriageDecision.SSD || ssdAllowed
            val (bg, fg) = decision.colors()
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledIconButton(
                    onClick = { onDecide(decision) },
                    enabled = enabled,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = bg, contentColor = fg),
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        painterResource(decision.iconRes()),
                        contentDescription = stringResource(decision.labelRes()),
                        modifier = Modifier.size(28.dp),
                    )
                }
                Text(
                    stringResource(decision.labelRes()),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
            }
        }
    }
}

@Composable
private fun Summary(state: TriageUiState, onApply: () -> Unit, onLeave: () -> Unit, onUndo: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.triage_done_title), style = MaterialTheme.typography.headlineMedium)
        if (state.items.isEmpty()) {
            Text(stringResource(R.string.triage_nothing), style = MaterialTheme.typography.bodyLarge)
        }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.triage_marked, ByteFormat.format(state.bytesMarked)),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(20.dp),
            )
        }
        TriageDecision.entries.forEach { d ->
            val n = state.counts[d] ?: 0
            if (n > 0) {
                val (bg, fg) = d.colors()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(d.iconRes()), contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
                    }
                    Text(
                        stringResource(d.labelRes()),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 14.dp).weight(1f),
                    )
                    Text(formatCount(n), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Button(onClick = onApply, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.triage_apply_now)) }
        OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.triage_leave_in_tray)) }
        if (state.canUndo) {
            TextButton(onClick = onUndo, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_undo)) }
        }
    }
}
