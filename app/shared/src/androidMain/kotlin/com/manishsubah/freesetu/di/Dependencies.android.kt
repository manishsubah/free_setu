package com.manishsubah.freesetu.di

import android.content.Context
import com.manishsubah.freesetu.AndroidFilePicker
import com.manishsubah.freesetu.background.TransferNotifications
import com.manishsubah.freesetu.background.TransferResultNotifier
import com.manishsubah.freesetu.background.TransferServiceStarter
import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceNames
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingHost
import com.manishsubah.freesetu.core.domain.OwnKey
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.PairingGuest
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ResumableFileSender
import com.manishsubah.freesetu.core.network.discovery.NsdAnnouncer
import com.manishsubah.freesetu.core.network.discovery.NsdDeviceDiscovery
import com.manishsubah.freesetu.core.network.discovery.NsdPairingDiscovery
import com.manishsubah.freesetu.core.network.discovery.NsdSearch
import com.manishsubah.freesetu.core.network.discovery.ServiceAnnouncer
import com.manishsubah.freesetu.core.network.localNetworkAccess
import com.manishsubah.freesetu.core.network.pairing.TlsMatchingGuest
import com.manishsubah.freesetu.core.network.pairing.TlsMatchingHost
import com.manishsubah.freesetu.core.network.pairing.TlsPairingGuest
import com.manishsubah.freesetu.core.network.pairing.TlsPairingHost
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.TlsPeerListener
import com.manishsubah.freesetu.core.network.tls.androidKeystoreIdentity
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import com.manishsubah.freesetu.core.storage.ContentUriSource
import com.manishsubah.freesetu.core.storage.MediaStoreSink
import com.manishsubah.freesetu.core.storage.SavedData
import com.manishsubah.freesetu.core.storage.savedPairedDevices
import com.manishsubah.freesetu.feature.devices.devicesModule
import com.manishsubah.freesetu.feature.pairing.pairingModule
import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scanModule
import com.manishsubah.freesetu.feature.settings.settingsModule
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.history.HistoryPlatform
import com.manishsubah.freesetu.feature.transfer.history.HistoryViewModel
import com.manishsubah.freesetu.feature.transfer.receiveModule
import com.manishsubah.freesetu.feature.transfer.runningTransfersModule
import com.manishsubah.freesetu.feature.transfer.send.ResumeCatalog
import com.manishsubah.freesetu.feature.transfer.send.SourceResolver
import com.manishsubah.freesetu.feature.transfer.sendModule
import com.manishsubah.freesetu.ownDevice
import com.manishsubah.freesetu.scan.CameraCodeScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module

/** Call this one on Android: the database needs a [context] to find the app's private folder. */
fun startDependencies(context: Context) {
    val app = startKoin { modules(platformModules() + module { single<Context> { context.applicationContext } }) }
    app.koin.get<TransferServiceStarter>().followTransfers()
    app.koin.get<TransferResultNotifier>().followTransfers()
}

private fun appScope() = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

internal actual fun platformModules(): List<Module> = listOf(
    sendModule(Dispatchers.IO),
    receiveModule,
    runningTransfersModule,
    pairingModule,
    scanModule,
    devicesModule,
    settingsModule,
    module {
        single { DeviceKind.Phone }
        // One for sending and receiving. Two at the same time would each create a new key on the first start.
        single { androidKeystoreIdentity() }
        single { TlsPeerConnector(Dispatchers.IO) { get() } }
        single<ResumableFileSender> {
            TlsFileSender(transfers = get(), connector = get(), ioDispatcher = Dispatchers.IO)
        } bind FileSender::class
        single { NsdSearch(Dispatchers.IO, localNetworkAccess { get() }) { get() } }
        single<DeviceDiscovery> { NsdDeviceDiscovery(get()) }
        single<PairingDiscovery> { NsdPairingDiscovery(get()) }
        single<FileSink> { MediaStoreSink(folderName = APP_NAME) { get() } }
        single<ServiceAnnouncer> { NsdAnnouncer { get() } }
        single {
            TlsPeerListener(Dispatchers.IO, transfers = get(), sink = get<FileSink>(), announcer = get(), access = localNetworkAccess { get() }) { get() }
        } bind PeerListener::class
        single { TransferServiceStarter(transfers = get(), appScope()) { get() } }
        single { TransferNotifications(context = get()) }
        single { TransferResultNotifier(transfers = get(), appScope(), notifications = get()) }
        single<FilePicker> { AndroidFilePicker(service = get()) }
        single<PairingGuest> {
            TlsPairingGuest(connector = get(), pairedDevices = get(), receivingPort = get<TlsPeerListener>()::openPort) {
                get<DeviceNames>().forPairing()
            }
        }
        single<MatchingGuest> {
            TlsMatchingGuest(
                Dispatchers.IO, connector = get(), pairedDevices = get(), receivingPort = get<TlsPeerListener>()::openPort,
            ) { get<DeviceNames>().forPairing() }
        }
        single<PairingHost> { TlsPairingHost(Dispatchers.IO, pairedDevices = get(), { get<DeviceNames>().forPairing() }) { get() } }
        single<MatchingHost> {
            TlsMatchingHost(Dispatchers.IO, pairedDevices = get(), announcer = get(), { get<DeviceNames>().forPairing() }) { get() }
        }
        single { CameraCodeScanner { get() } } bind CodeScanner::class
        single { OwnKey { get<TlsPeerConnector>().ownKey() } }
        single { savedPairedDevices(Dispatchers.IO) { get() } } bind PairedDevices::class
        single { get<SavedData>().unfinished }
        single { get<SavedData>().history }
        single {
            DeviceNames(get<SavedData>().localName, get()) {
                kotlinx.coroutines.withContext(Dispatchers.IO) { ownDevice(get()).name }
            }
        }
        viewModel { HistoryViewModel(get(), get()) }
        single {
            val format = java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.SHORT)
            HistoryPlatform(
                timestamp = { millis -> format.format(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())) },
                openDownloads = {
                    val intent = android.content.Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    get<Context>().startActivity(intent)
                },
            )
        }
        single {
            SourceResolver { ref ->
                val uri = android.net.Uri.parse(ref)
                if (uri.scheme == "content") ContentUriSource(get<Context>().contentResolver, uri) else null
            }
        }
        single { ResumeCatalog(get(), get(), Dispatchers.IO) }
    },
)
