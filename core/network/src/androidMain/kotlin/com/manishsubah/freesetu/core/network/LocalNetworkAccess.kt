package com.manishsubah.freesetu.core.network

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

private val CHECK_INTERVAL = 1.seconds

/**
 * Emits false until the user allows this app to use the local network, and then true. Android ends the app when the
 * user takes the permission back.
 */
fun localNetworkAccess(context: () -> Context): Flow<Boolean> = flow {
    // Android does not tell us when the user changes this in the settings.
    while (!isLocalNetworkAllowed(context())) {
        emit(false)
        delay(CHECK_INTERVAL)
    }
    emit(true)
}.distinctUntilChanged()

private fun isLocalNetworkAllowed(context: Context) = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
    context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
