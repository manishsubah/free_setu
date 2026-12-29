package com.manishsubah.freesetu.feature.transfer.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.EmptyMessage
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.component.keyboardFocusRing
import com.manishsubah.freesetu.core.designsystem.component.pagePadding
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.HistoryEntry
import com.manishsubah.freesetu.feature.transfer.resources.*
import com.manishsubah.freesetu.feature.transfer.ui.fileSizeText
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun HistoryScreen(onDevices: () -> Unit, viewModel: HistoryViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirming by remember(state.failed, state.entries.isEmpty()) { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val wide = minOf(maxWidth, 920.dp) >= 680.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        val gutter = pagePadding(maxWidth, maxHeight)
        // Reset scroll on a new query without recreating the focused filter buttons.
        val scroll = key(state.filter, state.beforeId) { rememberLazyListState() }
        LazyColumn(
            state = scroll,
            modifier = Modifier.widthIn(max = if (wide) 920.dp else 560.dp).fillMaxWidth(),
            contentPadding = PaddingValues(gutter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                ScreenTitle(stringResource(Res.string.history_title))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small, Alignment.CenterHorizontally)) {
                    HistoryFilter.entries.forEach { filter ->
                        val label = when (filter) {
                            HistoryFilter.All -> Res.string.history_all
                            HistoryFilter.Sent -> Res.string.history_sent
                            HistoryFilter.Received -> Res.string.history_received
                        }
                        FilterChip(
                            modifier = Modifier.keyboardFocusRing(),
                            selected = state.filter == filter,
                            onClick = { if (state.filter != filter) viewModel.select(filter) },
                            enabled = !state.clearing,
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            }
            item {
                when {
                    state.loading -> LoadingMessage(stringResource(Res.string.history_loading))
                    state.failed -> {
                        Column(
                            Modifier.padding(vertical = Spacing.medium),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
                        ) {
                            ErrorMessage(stringResource(Res.string.history_failed))
                            SecondaryButton(stringResource(Res.string.history_retry), viewModel::retry)
                        }
                    }
                    state.entries.isEmpty() -> EmptyHistory(state, onDevices) { viewModel.select(HistoryFilter.All) }
                    else -> HistoryActions(state, viewModel::openDownloads.takeIf { viewModel.canOpenDownloads }) { confirming = true }
                }
            }
            items(state.entries, key = { it.id }) { entry ->
                Column(Modifier.animateItem()) {
                    HistoryItem(entry, wide, remember(entry.completedAtMillis) { viewModel.timestamp(entry.completedAtMillis) })
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.medium)) {
                    if (state.beforeId != Long.MAX_VALUE) TextButton(modifier = Modifier.keyboardFocusRing(), onClick = viewModel::newer) { Text(stringResource(Res.string.history_newer)) }
                    if (state.hasOlder) TextButton(modifier = Modifier.keyboardFocusRing(), onClick = viewModel::older) { Text(stringResource(Res.string.history_older)) }
                }
            }
        }
    }
    if (confirming) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(Res.string.history_confirm)) },
            text = { Text(stringResource(Res.string.history_explain)) },
            dismissButton = { TextButton(modifier = Modifier.keyboardFocusRing(), onClick = { confirming = false }) { Text(stringResource(Res.string.cancel)) } },
            confirmButton = {
                TextButton(modifier = Modifier.keyboardFocusRing(), onClick = { confirming = false; viewModel.clearConfirmed() }) {
                    Text(stringResource(Res.string.history_clear), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}

@Composable
private fun EmptyHistory(state: HistoryUiState, onDevices: () -> Unit, onAll: () -> Unit) {
    val olderPage = state.beforeId != Long.MAX_VALUE
    val (title, detail) = when (state.filter) {
        HistoryFilter.All -> Res.string.history_empty_title to Res.string.history_empty
        HistoryFilter.Sent -> Res.string.history_empty_sent to Res.string.history_sent_help
        HistoryFilter.Received -> Res.string.history_empty_received to Res.string.history_received_help
    }
    Column(
        Modifier.widthIn(max = 460.dp).padding(vertical = Spacing.large),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        if (olderPage) {
            Text(stringResource(Res.string.history_page_empty), textAlign = TextAlign.Center)
        } else {
            EmptyMessage(stringResource(title), stringResource(detail))
        }
        if (olderPage || state.filter != HistoryFilter.All) {
            SecondaryButton(stringResource(Res.string.history_show_all), onAll)
        } else {
            SecondaryButton(stringResource(Res.string.history_devices), onDevices)
        }
    }
}

@Composable
private fun HistoryActions(state: HistoryUiState, downloads: (() -> Unit)?, clear: () -> Unit) {
    val desktop = koinInject<DeviceKind>() == DeviceKind.Laptop
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
        if (downloads != null && state.entries.any { it.incoming }) {
            TextButton(modifier = Modifier.keyboardFocusRing(), onClick = downloads) { Text(stringResource(if (desktop) Res.string.history_folder else Res.string.history_downloads)) }
        }
        if (state.filter == HistoryFilter.All) {
            TextButton(modifier = Modifier.keyboardFocusRing(), onClick = clear, enabled = !state.clearing) {
                Text(stringResource(Res.string.history_clear), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (state.clearFailed) ErrorMessage(stringResource(Res.string.history_clear_failed))
    if (state.downloadsFailed) ErrorMessage(stringResource(if (desktop) Res.string.history_folder_failed else Res.string.history_downloads_failed))
}

@Composable
private fun HistoryItem(entry: HistoryEntry, wide: Boolean, timestamp: String) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val details = "$timestamp  ·  ${fileSizeText(entry.size)}"
    HorizontalDivider(color = colors.outlineVariant)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.medium).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(
                if (entry.incoming) colors.primaryContainer else colors.tertiaryContainer, CircleShape,
            ).clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            val ink = if (entry.incoming) colors.onPrimaryContainer else colors.onTertiaryContainer
            Canvas(Modifier.size(20.dp)) {
                rotate(if (entry.incoming) 180f else 0f) {
                    val tip = Offset(size.width * .83f, size.height * .17f)
                    val stroke = 2.dp.toPx()
                    drawLine(ink, Offset(tip.y, tip.x), tip, stroke, StrokeCap.Round)
                    drawLine(ink, Offset(size.width * .3f, tip.y), tip, stroke, StrokeCap.Round)
                    drawLine(ink, Offset(tip.x, size.height * .7f), tip, stroke, StrokeCap.Round)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(entry.fileName, style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(if (entry.incoming) Res.string.history_from else Res.string.history_to, entry.deviceName),
                style = type.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (!wide) Text(details, style = type.bodySmall, color = colors.onSurfaceVariant)
        }
        if (wide) {
            Text(
                details, modifier = Modifier.widthIn(max = 240.dp), textAlign = TextAlign.End,
                style = type.bodySmall, color = colors.onSurfaceVariant,
            )
        }
    }
}
