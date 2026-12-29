package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

/**
 * One file, from its creation to its final name. It lives in its own coroutine, so the slow steps of several files
 * can overlap. That coroutine also owns the file: however the transfer ends, only a recorded interruption keeps a partial file.
 */
internal class SavingFile(scope: CoroutineScope, private val name: String, val index: Int, create: () -> IncomingFile) {
    var canKeep: () -> Boolean = { false }
    private val opened = CompletableDeferred<IncomingFile>()
    private val ending = CompletableDeferred<ReceiveFailure?>()
    private val result = scope.async { save(create) }

    /** Throws an IOException when the file could not be created. */
    suspend fun awaitOpened(): IncomingFile = opened.await()

    /** Publishes the file, or deletes it when there is a [failure]. Only the first call counts. */
    fun end(failure: ReceiveFailure?) {
        ending.complete(failure)
    }

    /** Waits until the file is saved or deleted. Needs a call of [end]. */
    suspend fun awaitResult(): ReceivedFile = result.await()

    private suspend fun save(create: () -> IncomingFile): ReceivedFile = try {
        create().use { file ->
            opened.complete(file)
            val failure = ending.await()
            if (failure == ReceiveFailure.Interrupted && canKeep()) file.keep()
            ReceivedFile(if (failure == null) file.finish().value else name, failure)
        }
    } catch (e: IOException) {
        opened.completeExceptionally(e)
        ReceivedFile(name, ending.await() ?: ReceiveFailure.CannotSave)
    }
}
