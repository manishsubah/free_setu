package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.DeviceRole
import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.MatchingHost
import com.manishsubah.freesetu.core.domain.Nearby
import com.manishsubah.freesetu.core.domain.OwnKey
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.network.discovery.JmDnsAnnouncer
import com.manishsubah.freesetu.core.network.discovery.ServiceAnnouncer
import com.manishsubah.freesetu.core.network.pairing.TlsMatchingHost
import com.manishsubah.freesetu.core.network.pairing.TlsPairingHost
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.TlsPeerListener
import com.manishsubah.freesetu.core.network.tls.savedIdentity
import com.manishsubah.freesetu.core.storage.FolderSink
import com.manishsubah.freesetu.core.storage.appDataFolder
import com.manishsubah.freesetu.core.storage.savedPairedDevices
import com.manishsubah.freesetu.feature.devices.devicesModule
import com.manishsubah.freesetu.feature.pairing.pairingHostModule
import com.manishsubah.freesetu.feature.settings.settingsModule
import com.manishsubah.freesetu.feature.transfer.receiveModule
import com.manishsubah.freesetu.ownDevice
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import org.koin.core.module.Module
import org.koin.dsl.module

private const val IDENTITY_FILE = "identity.p12"

internal actual fun platformModules(): List<Module> = listOf(
    receiveModule,
    pairingHostModule,
    devicesModule,
    settingsModule,
    module {
        single { DeviceRole.Receives }
        single<FileSink> { FolderSink(Path.of(System.getProperty("user.home"), "Downloads", APP_NAME)) }
        single { savedIdentity(appDataFolder().resolve(IDENTITY_FILE)) }
        single { OwnKey { withContext(Dispatchers.IO) { get<DeviceIdentity>().fingerprint } } }
        single<ServiceAnnouncer> { JmDnsAnnouncer(Dispatchers.IO) }
        single<PeerListener> { TlsPeerListener(Dispatchers.IO, sink = get(), announcer = get()) { get() } }
        // Laptops do not send yet, so they have nothing to search for.
        single { DeviceDiscovery { flowOf(Nearby.Found(emptyMap())) } }
        single { savedPairedDevices(Dispatchers.IO, appDataFolder()) }
        single<PairingHost> { TlsPairingHost(Dispatchers.IO, pairedDevices = get(), ::ownDevice) { get() } }
        single<MatchingHost> {
            TlsMatchingHost(Dispatchers.IO, pairedDevices = get(), announcer = get(), ::ownDevice) { get() }
        }
    },
)
