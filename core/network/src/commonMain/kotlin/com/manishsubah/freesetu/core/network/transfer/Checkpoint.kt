package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.TransferEntry
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Both peers persist the same random ID. A resume reuses the existing rows. */
internal class Checkpoint(private val store: UnfinishedTransfers, private val id: String) {
    suspend fun opened(index: Int, partial: PartialFileId) = store.opened(id, index, partial)
    suspend fun completed(index: Int, savedName: String? = null) = store.completed(id, index, savedName)
    suspend fun discard() = withContext(NonCancellable) { store.remove(id) }
}

internal suspend fun UnfinishedTransfers?.begin(
    id: String?,
    peer: KeyFingerprint,
    files: List<FileOffer>,
    sources: List<String?>? = null,
    customFolder: String? = null,
): Checkpoint? {
    if (this == null || id == null) return null
    val entries = files.mapIndexed { index, file -> TransferEntry(file, sources?.get(index)) }
    val record = UnfinishedTransfer(id, peer, sources == null, Clock.System.now().toEpochMilliseconds(), entries, customFolder)
    return if (start(record)) Checkpoint(this, id) else null
}

internal suspend fun UnfinishedTransfers.lookup(peer: KeyFingerprint, id: String, incoming: Boolean) =
    try {
        pending(peer).singleOrNull { it.id == id && it.peer == peer && it.incoming == incoming }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
