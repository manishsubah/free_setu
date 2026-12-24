package com.manishsubah.freesetu.core.network.discovery

import android.content.Context
import android.net.nsd.NsdManager
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retryWhen

private val RETRY_DELAY = 10.seconds

/**
 * Uses the search that is built into Android. All searches must share one instance, because older versions of
 * Android can look up only one service at a time.
 */
class NsdSearch(
    private val ioDispatcher: CoroutineDispatcher,
    private val access: Flow<Boolean>,
    private val context: () -> Context,
) {
    /** Null on the few devices without this feature. Typing an address still works there. */
    private val services by lazy { context().getSystemService(NsdManager::class.java)?.let(::NsdServices) }

    /** Emits [notAllowed] until the user allows the search, and then what [read] makes of the services that are there. */
    internal fun <T> search(type: String, notAllowed: T, read: (Collection<FoundService>) -> T): Flow<T> = flow {
        access.onEach { isAllowed -> if (!isAllowed) emit(notAllowed) }.first { it }
        emit(read(emptyList()))
        val found = services?.watch(type) ?: return@flow
        emitAll(
            found.map(read).retryWhen { cause, _ -> (cause is IOException).also { if (it) delay(RETRY_DELAY) } },
        )
    }.distinctUntilChanged().flowOn(ioDispatcher)
}
