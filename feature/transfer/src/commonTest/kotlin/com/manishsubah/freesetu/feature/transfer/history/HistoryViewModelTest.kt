package com.manishsubah.freesetu.feature.transfer.history

import androidx.lifecycle.ViewModelStore
import com.manishsubah.freesetu.core.domain.HistoryEntry
import com.manishsubah.freesetu.core.domain.TransferHistory
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private fun entry(id: Long) = HistoryEntry(id, "Mobile", id % 2 == 0L, "same.txt", 10, 123)
    private val rows = MutableStateFlow((101L downTo 1).map(::entry))
    private var fail = false
    private val history = object : TransferHistory {
        override fun page(beforeId: Long, limit: Int, incoming: Boolean?) = rows.map { values ->
            check(!fail)
            values.filter { it.id < beforeId && (incoming == null || it.incoming == incoming) }.take(limit)
        }

        override suspend fun clear() {
            check(!fail)
            rows.value = emptyList()
        }
    }
    private lateinit var model: HistoryViewModel
    private val state get() = model.state.value

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        model = HistoryViewModel(history, HistoryPlatform({ it.toString() }, { error("No file manager") }))
    }

    @AfterTest
    fun tearDown() {
        ViewModelStore().apply { put("history", model) }.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun failureBeforeTheQueryStartsCanRetryTheSameFilter() {
        var unavailable = true
        val store = object : TransferHistory by history {
            override fun page(beforeId: Long, limit: Int, incoming: Boolean?): kotlinx.coroutines.flow.Flow<List<HistoryEntry>> {
                check(!unavailable)
                return history.page(beforeId, limit, incoming)
            }
        }
        val screen = HistoryViewModel(store, HistoryPlatform({ it.toString() }, {}))
        try {
            assertTrue(screen.state.value.failed)
            screen.select(HistoryFilter.Sent)
            assertTrue(screen.state.value.failed)
            screen.clearConfirmed()
            unavailable = false
            screen.retry()
            assertEquals(HistoryFilter.Sent, screen.state.value.filter)
            assertFalse(screen.state.value.failed)
            assertEquals(50, screen.state.value.entries.size)
            assertTrue(screen.state.value.entries.none { it.incoming })
        } finally {
            ViewModelStore().apply { put("second", screen) }.clear()
        }
    }

    @Test
    fun aFailedObservationHidesStaleFilesAndDisablesPagingUntilRetry() {
        fail = true
        rows.value = rows.value.drop(1)
        assertTrue(state.failed)
        assertTrue(state.entries.isEmpty())
        assertFalse(state.hasOlder)
        model.older()
        assertEquals(Long.MAX_VALUE, state.beforeId)
        fail = false
        model.retry()
        assertEquals(rows.value.take(50), state.entries)
        assertEquals(1, rows.subscriptionCount.value)
    }

    @Test
    fun pagesDoNotOverlapAndOnlyOneQueryStaysActive() {
        val first = state.entries
        assertEquals(50, first.size)
        model.older()
        val second = state.entries
        model.older()
        assertEquals(rows.value, first + second + state.entries)
        assertFalse(state.hasOlder)
        model.newer()
        assertEquals(second, state.entries)
        assertEquals(1, rows.subscriptionCount.value)
    }

    @Test
    fun changingDirectionResetsTheCursorAndTracksNewFiles() {
        model.older()
        model.select(HistoryFilter.Received)
        assertEquals(50, state.entries.size)
        assertFalse(state.hasOlder)
        assertTrue(state.entries.all { it.incoming })
        rows.value = listOf(entry(102)) + rows.value
        assertTrue(state.hasOlder)
        assertEquals(102L, state.entries.first().id)
        model.select(HistoryFilter.Sent)
        assertTrue(state.entries.none { it.incoming })
        assertEquals(1, rows.subscriptionCount.value)
    }

    @Test
    fun filteredClearIsIgnoredAndFailedClearKeepsEntries() {
        model.select(HistoryFilter.Sent)
        model.clearConfirmed()
        assertEquals(101, rows.value.size)
        model.select(HistoryFilter.All)
        fail = true
        model.clearConfirmed()
        assertTrue(state.clearFailed)
        assertFalse(state.clearing)
        assertTrue(state.entries.isNotEmpty())
        fail = false
        model.clearConfirmed()
        assertTrue(state.entries.isEmpty())
        assertFalse(state.clearFailed)
    }

    @Test
    fun readAndDownloadsFailuresCanBeRecoveredWithoutLosingData() {
        fail = true
        model.retry()
        assertTrue(state.failed)
        fail = false
        model.retry()
        assertFalse(state.failed)
        model.openDownloads()
        assertTrue(state.downloadsFailed)
        assertEquals(50, state.entries.size)
    }
}
