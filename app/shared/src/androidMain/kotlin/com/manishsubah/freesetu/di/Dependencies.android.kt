package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.AndroidFilePicker
import com.manishsubah.freesetu.DeviceRole
import com.manishsubah.freesetu.SampleDeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.NearbyDevice
import com.manishsubah.freesetu.core.domain.OwnKey
import com.manishsubah.freesetu.core.domain.PeerConnector
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.androidKeystoreIdentity
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import com.manishsubah.freesetu.feature.devices.devicesModule
import com.manishsubah.freesetu.feature.settings.settingsModule
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.sendModule
import kotlinx.coroutines.Dispatchers
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.module

internal actual fun platformModules(): List<Module> = listOf(
    sendModule,
    devicesModule,
    settingsModule,
    module {
        single { DeviceRole.Sends }
        single { TlsPeerConnector(Dispatchers.IO) { androidKeystoreIdentity() } } bind PeerConnector::class
        single<FileSender> { TlsFileSender(connector = get(), ioDispatcher = Dispatchers.IO) }
        single<FilePicker> { AndroidFilePicker }
        single { OwnKey { get<PeerConnector>().ownKey() } }
        single<DeviceDiscovery> {
            SampleDeviceDiscovery(
                listOf(
                    NearbyDevice("sample-1", "Office Mac", DeviceKind.Laptop),
                    NearbyDevice("sample-2", "Home Windows", DeviceKind.Laptop),
                ),
            )
        }
    },
)
