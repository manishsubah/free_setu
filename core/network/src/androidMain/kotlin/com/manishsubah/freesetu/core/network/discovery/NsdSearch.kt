package com.manishsubah.freesetu.core.network.discovery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.os.Build
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen

private val RETRY_DELAY = 10.seconds
private val PERMISSION_CHECK_INTERVAL = 1.seconds

/**
 * Uses the search that is built into Android. All searches must share one instance, because older versions of
 * Android can look up only one service at a time.
 */
class NsdSearch(
    private val ioDispatcher: CoroutineDispatcher,
    private val isAllowed: (Context) -> Boolean = ::canUseLocalNetwork,
    private val context: () -> Context,
) {
    /** Null on the few devices without this feature. Typing an address still works there. */
    private val services by lazy { context().getSystemService(NsdManager::class.java)?.let(::NsdServices) }

    /** Emits [notAllowed] until the user allows the search, and then what [read] makes of the services that are there. */
    internal fun <T> search(type: String, notAllowed: T, read: (Collection<FoundService>) -> T): Flow<T> = flow {
        while (!isAllowed(context())) {
            emit(notAllowed)
            // Android does not tell us when the user changes this in the settings.
            delay(PERMISSION_CHECK_INTERVAL)
        }
        emit(read(emptyList()))
        val found = services?.watch(type) ?: return@flow
        emitAll(
            found.map(read).retryWhen { cause, _ -> (cause is IOException).also { if (it) delay(RETRY_DELAY) } },
        )
    }.distinctUntilChanged().flowOn(ioDispatcher)
}

private fun canUseLocalNetwork(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
    context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
