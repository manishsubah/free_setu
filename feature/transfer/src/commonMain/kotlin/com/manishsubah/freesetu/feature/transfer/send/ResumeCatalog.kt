package com.manishsubah.freesetu.feature.transfer.send

import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Only local references saved by the sending app are resolved here. */
fun interface SourceResolver {
    fun resolve(reference: String): FileSource?
}

data class PendingSend(
    val id: String,
    val peer: KeyFingerprint,
    val names: List<String>,
    val totalBytes: Long,
    val completed: Int,
)

class ResumeCatalog(
    private val store: UnfinishedTransfers,
    private val resolver: SourceResolver,
    private val io: CoroutineDispatcher,
) {
    suspend fun list(peers: Set<KeyFingerprint>): List<PendingSend> = withContext(io) {
        peers.flatMap { peer -> store.pending(peer).filter { !it.incoming && it.peer == peer } }
            .sortedByDescending { it.startedAtMillis }
            .map { batch ->
                PendingSend(
                    batch.id, batch.peer, batch.files.map { it.offer.name.value },
                    batch.files.sumOf { it.offer.size }, batch.files.count { it.completed },
                )
            }
    }

    suspend fun find(peer: KeyFingerprint, id: String) =
        store.pending(peer).singleOrNull { !it.incoming && it.peer == peer && it.id == id }

    suspend fun sources(batch: UnfinishedTransfer, picked: List<FileSource>?): List<FileSource>? = withContext(io) {
        try {
            val references = batch.files.map { it.source ?: return@withContext null }
            val files = picked ?: references.map { resolver.resolve(it) ?: return@withContext null }
            if (files.map { it.reference() } != references) return@withContext null
            // A content URI can still exist after its temporary read permission has expired.
            files.forEach { it.open().close() }
            files
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun forget(peer: KeyFingerprint, id: String) {
        if (find(peer, id) != null) store.remove(id)
    }
}
