package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.FileIOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

private val CHECK_INTERVAL = 5.seconds

/** Emits the addresses now, and again when they change. Java cannot tell us about a change, so this looks regularly. */
internal fun watchLocalAddresses(): Flow<List<String>> = flow {
    while (true) {
        try {
            emit(localAddresses().sorted())
        } catch (_: FileIOException) {
            // A network can disappear while it is being read. The next look finds the new state.
        }
        delay(CHECK_INTERVAL)
    }
}.distinctUntilChanged()
