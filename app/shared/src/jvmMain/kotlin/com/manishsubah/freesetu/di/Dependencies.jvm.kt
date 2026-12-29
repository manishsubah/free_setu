package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.DesktopFilePicker
import com.manishsubah.freesetu.DesktopFolderActions
import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceNames
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingHost
import com.manishsubah.freesetu.core.domain.OwnKey
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ResumableFileSender
import com.manishsubah.freesetu.core.network.discovery.JmDnsAnnouncer
import com.manishsubah.freesetu.core.network.discovery.JmDnsDeviceDiscovery
import com.manishsubah.freesetu.core.network.discovery.JmDnsPairingDiscovery
import com.manishsubah.freesetu.core.network.discovery.JmDnsSearch
import com.manishsubah.freesetu.core.network.discovery.ServiceAnnouncer
import com.manishsubah.freesetu.core.network.pairing.TlsMatchingGuest
import com.manishsubah.freesetu.core.network.pairing.TlsMatchingHost
import com.manishsubah.freesetu.core.network.pairing.TlsPairingHost
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.TlsPeerListener
import com.manishsubah.freesetu.core.network.tls.savedIdentity
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import com.manishsubah.freesetu.core.storage.DesktopDownloads
import com.manishsubah.freesetu.core.storage.PathSource
import com.manishsubah.freesetu.core.storage.SavedData
import com.manishsubah.freesetu.core.storage.appDataFolder
import com.manishsubah.freesetu.core.storage.savedPairedDevices
import com.manishsubah.freesetu.feature.devices.devicesModule
import com.manishsubah.freesetu.feature.pairing.pairingModule
import com.manishsubah.freesetu.feature.settings.DownloadFolderViewModel
import com.manishsubah.freesetu.feature.settings.settingsModule
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.history.HistoryPlatform
import com.manishsubah.freesetu.feature.transfer.history.HistoryViewModel
import com.manishsubah.freesetu.feature.transfer.receiveModule
import com.manishsubah.freesetu.feature.transfer.send.ResumeCatalog
import com.manishsubah.freesetu.feature.transfer.send.SourceResolver
import com.manishsubah.freesetu.feature.transfer.sendModule
import com.manishsubah.freesetu.ownDevice
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

private const val IDENTITY_FILE = "identity.p12"

internal actual fun platformModules(): List<Module> = listOf(
    sendModule(Dispatchers.IO),
    receiveModule,
    pairingModule,
    devicesModule,
    settingsModule,
    module {
        single { DeviceKind.Laptop }
        single {
            DesktopDownloads(
                get<SavedData>().downloadFolder, Path.of(System.getProperty("user.home"), "Downloads", APP_NAME),
                appDataFolder(), Dispatchers.IO,
            )
        }
        viewModel { DownloadFolderViewModel(DesktopFolderActions(get())) }
        single { savedIdentity(appDataFolder().resolve(IDENTITY_FILE)) }
        single { OwnKey { withContext(Dispatchers.IO) { get<DeviceIdentity>().fingerprint } } }
        single<ServiceAnnouncer> { JmDnsAnnouncer(Dispatchers.IO) }
        single { TlsPeerListener(Dispatchers.IO, transfers = get(), sink = get<DesktopDownloads>(), announcer = get()) { get() } } bind PeerListener::class
        single { TlsPeerConnector(Dispatchers.IO) { get() } }
        single<ResumableFileSender> {
            TlsFileSender(transfers = get(), connector = get(), ioDispatcher = Dispatchers.IO)
        } bind FileSender::class
        single { JmDnsSearch(Dispatchers.IO) }
        single<DeviceDiscovery> { JmDnsDeviceDiscovery(get()) }
        single<PairingDiscovery> { JmDnsPairingDiscovery(get()) }
        single<FilePicker> { DesktopFilePicker() }
        single { savedPairedDevices(Dispatchers.IO, appDataFolder()) } bind PairedDevices::class
        single { get<SavedData>().unfinished }
        single { get<SavedData>().history }
        single {
            DeviceNames(get<SavedData>().localName, get()) {
                kotlinx.coroutines.withContext(Dispatchers.IO) { ownDevice().name }
            }
        }
        viewModel { HistoryViewModel(get(), get()) }
        single {
            val format = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)
            HistoryPlatform(
                timestamp = { millis -> format.format(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())) },
                openDownloads = get<DesktopDownloads>()::openFolder,
            )
        }
        single { SourceResolver { ref -> PathSource(Path.of(ref)) } }
        single { ResumeCatalog(get(), get(), Dispatchers.IO) }
        single<PairingHost> { TlsPairingHost(Dispatchers.IO, pairedDevices = get(), { get<DeviceNames>().forPairing() }) { get() } }
        single<MatchingHost> {
            TlsMatchingHost(Dispatchers.IO, pairedDevices = get(), announcer = get(), { get<DeviceNames>().forPairing() }) { get() }
        }
        single<MatchingGuest> {
            TlsMatchingGuest(
                Dispatchers.IO, connector = get(), pairedDevices = get(), receivingPort = get<TlsPeerListener>()::openPort,
                { get<DeviceNames>().forPairing() },
            )
        }
    },
)
