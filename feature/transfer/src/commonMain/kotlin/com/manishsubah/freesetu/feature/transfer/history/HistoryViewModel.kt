package com.manishsubah.freesetu.feature.transfer.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.HistoryEntry
import com.manishsubah.freesetu.core.domain.TransferHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class HistoryPlatform(val timestamp: (Long) -> String, val openDownloads: (suspend () -> Unit)? = null)

enum class HistoryFilter(val incoming: Boolean?) { All(null), Sent(false), Received(true) }

data class HistoryUiState(
    val filter: HistoryFilter = HistoryFilter.All,
    val entries: List<HistoryEntry> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val hasOlder: Boolean = false,
    val beforeId: Long = Long.MAX_VALUE,
    val clearing: Boolean = false,
    val clearFailed: Boolean = false,
    val downloadsFailed: Boolean = false,
)

private const val PAGE_SIZE = 50

class HistoryViewModel(private val history: TransferHistory, private val platform: HistoryPlatform) : ViewModel() {
    private val mutable = MutableStateFlow(HistoryUiState())
    val state = mutable.asStateFlow()
    private var observation: Job? = null
    private val cursors = mutableListOf(Long.MAX_VALUE)

    init {
        observe(HistoryFilter.All)
    }

    val canOpenDownloads get() = platform.openDownloads != null

    fun timestamp(millis: Long) = platform.timestamp(millis)

    fun select(filter: HistoryFilter) {
        if (state.value.clearing) return
        cursors.clear()
        cursors.add(Long.MAX_VALUE)
        observe(filter)
    }

    fun older() {
        val page = state.value
        if (!page.hasOlder || page.clearing) return
        cursors.add(page.entries.last().id)
        observe(page.filter)
    }

    fun newer() {
        if (cursors.size == 1 || state.value.clearing) return
        cursors.removeAt(cursors.lastIndex)
        observe(state.value.filter)
    }

    fun retry() = observe(state.value.filter)

    private fun observe(filter: HistoryFilter) {
        observation?.cancel()
        val before = cursors.last()
        mutable.value = HistoryUiState(filter, beforeId = before)
        observation = viewModelScope.launch {
            flow { emitAll(history.page(before, PAGE_SIZE + 1, filter.incoming)) }
                .catch { failure ->
                    if (failure is CancellationException) throw failure
                    mutable.update {
                        it.copy(entries = emptyList(), loading = false, failed = true, hasOlder = false)
                    }
                }
                .collect { rows ->
                    mutable.update {
                        it.copy(entries = rows.take(PAGE_SIZE), loading = false, hasOlder = rows.size > PAGE_SIZE)
                    }
                }
        }
    }

    fun clearConfirmed() {
        val page = state.value
        if (page.clearing || page.failed || page.entries.isEmpty() || page.filter != HistoryFilter.All) return
        mutable.update { it.copy(clearing = true, clearFailed = false) }
        viewModelScope.launch {
            try {
                history.clear()
                cursors.clear()
                cursors.add(Long.MAX_VALUE)
                observe(HistoryFilter.All)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(clearing = false, clearFailed = true) }
            }
        }
    }

    fun openDownloads() {
        val open = platform.openDownloads ?: return
        viewModelScope.launch {
            try {
                open()
                mutable.update { it.copy(downloadsFailed = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutable.update { it.copy(downloadsFailed = true) }
            }
        }
    }
}
