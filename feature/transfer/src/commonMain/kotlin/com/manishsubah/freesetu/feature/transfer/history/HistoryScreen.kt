package com.manishsubah.freesetu.feature.transfer.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manishsubah.freesetu.core.designsystem.component.ErrorMessage
import com.manishsubah.freesetu.core.designsystem.component.LoadingMessage
import com.manishsubah.freesetu.core.designsystem.component.ScreenTitle
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.core.designsystem.theme.Spacing
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.HistoryEntry
import com.manishsubah.freesetu.feature.transfer.resources.*
import com.manishsubah.freesetu.feature.transfer.ui.fileSizeText
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun HistoryScreen(viewModel: HistoryViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirming by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        key(state.filter, state.beforeId) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                contentPadding = PaddingValues(Spacing.large),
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
                            ErrorMessage(stringResource(Res.string.history_failed))
                            SecondaryButton(stringResource(Res.string.history_retry), viewModel::retry)
                        }
                        state.entries.isEmpty() -> {
                            val message = when (state.filter) {
                                HistoryFilter.All -> Res.string.history_empty
                                HistoryFilter.Sent -> Res.string.history_empty_sent
                                HistoryFilter.Received -> Res.string.history_empty_received
                            }
                            Text(stringResource(message), Modifier.padding(Spacing.large), textAlign = TextAlign.Center)
                        }
                        else -> HistoryActions(state, viewModel::openDownloads) { confirming = true }
                    }
                }
                items(state.entries, key = { it.id }) { entry ->
                    Column(Modifier.animateItem()) {
                        HistoryItem(entry, remember(entry.completedAtMillis) { viewModel.timestamp(entry.completedAtMillis) })
                    }
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.medium)) {
                        if (state.beforeId != Long.MAX_VALUE) TextButton(onClick = viewModel::newer) { Text(stringResource(Res.string.history_newer)) }
                        if (state.hasOlder) TextButton(onClick = viewModel::older) { Text(stringResource(Res.string.history_older)) }
                    }
                }
            }
        }
    }
    if (confirming) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(Res.string.history_confirm)) },
            text = { Text(stringResource(Res.string.history_explain)) },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text(stringResource(Res.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = { confirming = false; viewModel.clearConfirmed() }) {
                    Text(stringResource(Res.string.history_clear), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}

@Composable
private fun HistoryActions(state: HistoryUiState, downloads: () -> Unit, clear: () -> Unit) {
    val desktop = koinInject<DeviceKind>() == DeviceKind.Laptop
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
        if (state.entries.any { it.incoming }) {
            TextButton(onClick = downloads) { Text(stringResource(if (desktop) Res.string.history_folder else Res.string.history_downloads)) }
        }
        if (state.filter == HistoryFilter.All) {
            TextButton(onClick = clear, enabled = !state.clearing) {
                Text(stringResource(Res.string.history_clear), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (state.clearFailed) ErrorMessage(stringResource(Res.string.history_clear_failed))
    if (state.downloadsFailed) ErrorMessage(stringResource(if (desktop) Res.string.history_folder_failed else Res.string.history_downloads_failed))
}

@Composable
private fun HistoryItem(entry: HistoryEntry, timestamp: String) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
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
            Text("$timestamp  ·  ${fileSizeText(entry.size)}", style = type.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
