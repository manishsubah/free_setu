package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.PartialFiles
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import com.manishsubah.freesetu.core.domain.FileIOException as IOException

/** Only the receiver's own saved IDs may be used to open a partial file. */
internal class ResumePlan(private val saved: UnfinishedTransfer, private val storage: PartialFiles) {
    val offsets: List<Long?> = saved.files.map { entry ->
        if (entry.completed) null else {
            val length = entry.partial?.let { storage.read(it)?.use { file -> file.size } } ?: 0L
            if (length !in 0..entry.offer.size) throw IOException("Invalid partial length")
            length
        }
    }

    val remaining = offsets.mapIndexed { index, offset ->
        if (offset == null) 0L else saved.files[index].offer.size - offset
    }.sum()

    fun reopen(index: Int): IncomingFile? {
        val entry = saved.files[index]
        val id = entry.partial ?: return null
        return storage.reopen(id, entry.offer.name)
            ?: if (offsets[index] == 0L) null else throw IOException("Partial file disappeared")
    }

    fun hashPrefix(index: Int, hash: FileHash) {
        val length = offsets[index] ?: return
        val id = saved.files[index].partial ?: return
        val input = storage.read(id) ?: if (length == 0L) return else throw IOException("Missing partial")
        input.use {
            val buffer = ByteArray(CHUNK_SIZE)
            var remaining = length
            while (true) {
                val count = it.read(buffer)
                if (count == -1) break
                if (count <= 0 || count > remaining) throw IOException("Partial changed")
                hash.add(buffer, count)
                remaining -= count
            }
            if (remaining != 0L) throw IOException("Partial changed")
        }
    }
}
