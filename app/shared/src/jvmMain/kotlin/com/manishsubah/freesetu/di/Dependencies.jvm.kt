package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.DeviceRole
import com.manishsubah.freesetu.SampleDeviceDiscovery
import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.NearbyDevice
import com.manishsubah.freesetu.core.domain.OwnKey
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.TlsPeerListener
import com.manishsubah.freesetu.core.network.tls.createSelfSignedIdentity
import com.manishsubah.freesetu.core.storage.FolderSink
import com.manishsubah.freesetu.feature.devices.devicesModule
import com.manishsubah.freesetu.feature.settings.settingsModule
import com.manishsubah.freesetu.feature.transfer.receiveModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.module.Module
import org.koin.dsl.module
import java.nio.file.Path

internal actual fun platformModules(): List<Module> = listOf(
    receiveModule,
    devicesModule,
    settingsModule,
    module {
        single { DeviceRole.Receives }
        single<FileSink> { FolderSink(Path.of(System.getProperty("user.home"), "Downloads", APP_NAME)) }
        // The laptop gets a new key each time it starts. Phase 4 saves it.
        single { createSelfSignedIdentity() }
        single { OwnKey { withContext(Dispatchers.IO) { get<DeviceIdentity>().fingerprint } } }
        single<PeerListener> { TlsPeerListener(Dispatchers.IO, sink = get()) { get() } }
        single<DeviceDiscovery> {
            SampleDeviceDiscovery(
                listOf(
                    NearbyDevice("sample-1", "Pixel 10", DeviceKind.Phone),
                    NearbyDevice("sample-2", "Galaxy S26", DeviceKind.Phone),
                ),
            )
        }
    },
)
