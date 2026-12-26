package com.manishsubah.freesetu.core.storage

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import androidx.room3.Query
import com.manishsubah.freesetu.core.domain.HistoryEntry
import com.manishsubah.freesetu.core.domain.TransferHistory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

@Entity(tableName = "transfer_history", indices = [Index("incoming", "id")])
internal data class HistoryRow(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val deviceName: String,
    val incoming: Boolean,
    val fileName: String,
    val size: Long,
    val completedAtMillis: Long,
)

@Dao
internal interface HistoryDao {
    @Query("SELECT * FROM transfer_history WHERE id < :beforeId ORDER BY id DESC LIMIT :limit")
    fun page(beforeId: Long, limit: Int): Flow<List<HistoryEntry>>

    @Query("SELECT * FROM transfer_history WHERE incoming = :incoming AND id < :beforeId ORDER BY id DESC LIMIT :limit")
    fun byDirection(incoming: Boolean, beforeId: Long, limit: Int): Flow<List<HistoryEntry>>

    @Query("DELETE FROM transfer_history")
    suspend fun clear()
}

internal class RoomHistory(
    private val io: CoroutineDispatcher,
    private val database: Lazy<AppDatabase>,
) : TransferHistory {
    override fun page(beforeId: Long, limit: Int, incoming: Boolean?): Flow<List<HistoryEntry>> {
        require(limit in 1..200)
        return flow {
            val dao = database.value.history()
            emitAll(if (incoming == null) dao.page(beforeId, limit) else dao.byDirection(incoming, beforeId, limit))
        }.flowOn(io)
    }

    override suspend fun clear() = withContext(io) { database.value.history().clear() }
}
