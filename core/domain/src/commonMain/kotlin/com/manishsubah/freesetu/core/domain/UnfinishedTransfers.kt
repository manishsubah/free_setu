package com.manishsubah.freesetu.core.domain

/** File positions are significant, even when two files have the same name. */
data class TransferEntry(
    val offer: FileOffer,
    val source: String? = null,
    val partial: PartialFileId? = null,
    val completed: Boolean = false,
) {
    override fun toString() = "TransferEntry(size=${offer.size}, completed=$completed)"
}

data class UnfinishedTransfer(
    val id: String,
    val peer: KeyFingerprint,
    val incoming: Boolean,
    val startedAtMillis: Long,
    val files: List<TransferEntry>,
    val customFolder: String? = null,
) {
    override fun toString() = "UnfinishedTransfer(incoming=$incoming, files=${files.size})"
}

/** A failed checkpoint must not prevent an otherwise healthy live transfer. */
interface UnfinishedTransfers {
    suspend fun start(transfer: UnfinishedTransfer): Boolean
    suspend fun opened(id: String, position: Int, partial: PartialFileId): Boolean
    suspend fun completed(id: String, position: Int, savedName: String? = null)
    suspend fun remove(id: String)
    suspend fun pending(peer: KeyFingerprint): List<UnfinishedTransfer>
}
