package com.manishsubah.freesetu.core.domain

import kotlinx.coroutines.flow.Flow

/** A confirmed file. Display names are never paths or permission to open a file. */
data class HistoryEntry(
    val id: Long,
    val deviceName: String,
    val incoming: Boolean,
    val fileName: String,
    val size: Long,
    val completedAtMillis: Long,
)

interface TransferHistory {
    /** Newest first. Pass the last visible ID to read older entries. */
    fun page(beforeId: Long = Long.MAX_VALUE, limit: Int = 50, incoming: Boolean? = null): Flow<List<HistoryEntry>>

    /** Removes only local history, leaving saved files and unfinished transfers alone. */
    suspend fun clear()
}
