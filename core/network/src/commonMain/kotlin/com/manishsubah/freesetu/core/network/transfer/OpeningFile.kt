package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.FileIOException as IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A file that is opened before its turn. The coroutine that opens it also closes it, so nothing stays open when the
 * transfer ends early.
 */
internal class OpeningFile(scope: CoroutineScope, source: FileSource) {
    private val opened = CompletableDeferred<OpenFile>()
    private val done = CompletableDeferred<Unit>()

    init {
        scope.launch {
            try {
                source.open().use {
                    opened.complete(it)
                    done.await()
                }
            } catch (e: IOException) {
                opened.completeExceptionally(e)
            }
        }
    }

    /** Throws an IOException when the file could not be opened. */
    suspend fun awaitOpened(): OpenFile = opened.await()

    fun close() {
        done.complete(Unit)
    }
}
