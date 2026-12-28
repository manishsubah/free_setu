package com.manishsubah.freesetu.core.storage

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.TransferEntry
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.time.Clock

@Entity(
    tableName = "unfinished",
    primaryKeys = ["id", "position"],
    indices = [Index("peer")],
    foreignKeys = [ForeignKey(
        entity = PairedDeviceRow::class,
        parentColumns = ["key"],
        childColumns = ["peer"],
        onDelete = ForeignKey.CASCADE,
    )],
)
internal data class TransferRow(
    val id: String,
    val position: Int,
    val peer: String,
    val incoming: Boolean,
    val started: Long,
    val name: String,
    val size: Long,
    val source: String?,
    val partial: String?,
    val completed: Boolean,
    val customFolder: String?,
) {
    override fun toString() = "TransferRow(position=$position, size=$size, completed=$completed)"
}

@Dao
internal interface TransferDao {
    @Insert
    suspend fun insert(rows: List<TransferRow>)

    @Query("SELECT * FROM unfinished WHERE peer = :peer ORDER BY started, id, position")
    suspend fun pending(peer: String): List<TransferRow>

    @Query("UPDATE unfinished SET partial = :partial WHERE id = :id AND position = :position AND completed = 0")
    suspend fun opened(id: String, position: Int, partial: String): Int

    // Copy only display metadata, once per position, before discarding the resume state.
    @Query("""
        INSERT INTO transfer_history (deviceName, incoming, fileName, size, completedAtMillis)
        SELECT p.name, u.incoming, COALESCE(:savedName, u.name), u.size, :now
        FROM unfinished u JOIN paired_device p ON p.`key` = u.peer
        WHERE u.id = :id AND u.position = :position AND u.completed = 0
    """)
    suspend fun archive(id: String, position: Int, savedName: String?, now: Long)

    @Query("UPDATE unfinished SET completed = 1, partial = NULL WHERE id = :id AND position = :position AND completed = 0")
    suspend fun markCompleted(id: String, position: Int)

    @Transaction
    suspend fun complete(id: String, position: Int, savedName: String?, now: Long) {
        archive(id, position, savedName, now)
        markCompleted(id, position)
    }

    @Query("DELETE FROM unfinished WHERE id = :id")
    suspend fun remove(id: String)

    @Query("DELETE FROM unfinished WHERE started <= :cutoff")
    suspend fun expire(cutoff: Long)
}

internal class RoomTransfers(
    private val io: CoroutineDispatcher,
    private val database: Lazy<AppDatabase>,
) : UnfinishedTransfers {
    private suspend fun write(block: suspend TransferDao.() -> Boolean) = withContext(io) {
        try {
            database.value.unfinished().block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun TransferDao.cleanup() = expire(Clock.System.now().toEpochMilliseconds() - 7L * 86_400_000)

    override suspend fun start(transfer: UnfinishedTransfer) = write {
        if (transfer.files.isEmpty()) return@write false
        cleanup()
        insert(transfer.files.mapIndexed { index, file ->
            TransferRow(
                transfer.id, index, transfer.peer.hex, transfer.incoming, transfer.startedAtMillis,
                file.offer.name.value, file.offer.size, file.source, file.partial?.value, file.completed,
                transfer.customFolder.takeIf { transfer.incoming && index == 0 },
            )
        })
        true
    }

    override suspend fun opened(id: String, position: Int, partial: PartialFileId) = write {
        opened(id, position, partial.value) == 1
    }

    override suspend fun completed(id: String, position: Int, savedName: String?) {
        write {
            complete(id, position, savedName, Clock.System.now().toEpochMilliseconds())
            true
        }
    }

    override suspend fun remove(id: String) {
        write { remove(id); true }
    }

    override suspend fun pending(peer: KeyFingerprint) = withContext(io) {
        val dao = database.value.unfinished()
        dao.cleanup()
        dao.pending(peer.hex).groupBy { it.id }.map { (id, rows) ->
            val first = rows.first()
            UnfinishedTransfer(id, peer, first.incoming, first.started, rows.map {
                TransferEntry(
                    FileOffer(SafeFileName.from(it.name), it.size), it.source,
                    it.partial?.let(::PartialFileId), it.completed,
                )
            }, first.customFolder)
        }
    }
}
