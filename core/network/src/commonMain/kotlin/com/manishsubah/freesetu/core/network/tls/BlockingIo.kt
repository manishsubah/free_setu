package com.manishsubah.freesetu.core.network.tls

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import com.manishsubah.freesetu.core.domain.FileIOException as IOException

/**
 * Runs blocking socket code on [dispatcher], and closes [resource] if it fails or is cancelled.
 *
 * Cancelling a coroutine does not interrupt a thread that is waiting on a socket. Closing the socket does.
 */
internal suspend fun <T> closingOnFailure(
    resource: AutoCloseable,
    dispatcher: CoroutineDispatcher,
    block: suspend CoroutineScope.() -> T,
): T = coroutineScope {
    val work = async(dispatcher) {
        try {
            block()
        } catch (e: IOException) {
            // When we closed the socket ourselves, report the cancellation and not the socket error.
            ensureActive()
            throw e
        }
    }
    try {
        work.await()
    } catch (e: Throwable) {
        resource.close()
        throw e
    }
}
