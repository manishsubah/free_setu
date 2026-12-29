@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.IosFilePicker
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.DeviceNames
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingHost
import com.manishsubah.freesetu.core.domain.OwnKey
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ResumableFileSender
import com.manishsubah.freesetu.core.network.discovery.BonjourAnnouncer
import com.manishsubah.freesetu.core.network.discovery.ServiceAnnouncer
import com.manishsubah.freesetu.core.network.discovery.iosDeviceDiscovery
import com.manishsubah.freesetu.core.network.discovery.iosPairingDiscovery
import com.manishsubah.freesetu.core.network.pairing.TlsMatchingGuest
import com.manishsubah.freesetu.core.network.pairing.TlsMatchingHost
import com.manishsubah.freesetu.core.network.pairing.TlsPairingHost
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.TlsPeerListener
import com.manishsubah.freesetu.core.network.tls.iosKeychainIdentity
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import com.manishsubah.freesetu.core.storage.IosDownloads
import com.manishsubah.freesetu.core.storage.IosPickedFile
import com.manishsubah.freesetu.core.storage.SavedData
import com.manishsubah.freesetu.core.storage.iosSavedData
import com.manishsubah.freesetu.feature.devices.devicesModule
import com.manishsubah.freesetu.feature.pairing.pairingModule
import com.manishsubah.freesetu.feature.settings.settingsModule
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.history.HistoryPlatform
import com.manishsubah.freesetu.feature.transfer.history.HistoryViewModel
import com.manishsubah.freesetu.feature.transfer.receiveModule
import com.manishsubah.freesetu.feature.transfer.send.ResumeCatalog
import com.manishsubah.freesetu.feature.transfer.send.SourceResolver
import com.manishsubah.freesetu.feature.transfer.sendModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import org.koin.core.module.Module
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.bind
import org.koin.dsl.module
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.dateWithTimeIntervalSince1970

internal actual fun platformModules(): List<Module> = listOf(
    sendModule(Dispatchers.IO),
    receiveModule,
    pairingModule,
    devicesModule,
    settingsModule,
    module {
        single { DeviceKind.Phone }
        single { iosSavedData(Dispatchers.IO) } bind PairedDevices::class
        single { get<SavedData>().unfinished }
        single { get<SavedData>().history }
        single { DeviceNames(get<SavedData>().localName, get()) { checkNotNull(DeviceName.from("iPhone")) } }
        single { iosKeychainIdentity() }
        single { IosDownloads() }
        single<ServiceAnnouncer> { BonjourAnnouncer() }
        single { iosDeviceDiscovery() }
        single { iosPairingDiscovery() }
        single { TlsPeerListener(Dispatchers.IO, sink = get<IosDownloads>(), announcer = get(), transfers = get()) { get() } } bind PeerListener::class
        single { TlsPeerConnector(Dispatchers.IO) { get() } }
        single { OwnKey { get<TlsPeerConnector>().ownKey() } }
        single<ResumableFileSender> {
            TlsFileSender(connector = get(), ioDispatcher = Dispatchers.IO, transfers = get())
        } bind FileSender::class
        single<PairingHost> { TlsPairingHost(Dispatchers.IO, get(), { get<DeviceNames>().forPairing() }) { get() } }
        single<MatchingHost> { TlsMatchingHost(Dispatchers.IO, get(), get(), { get<DeviceNames>().forPairing() }) { get() } }
        single<MatchingGuest> {
            TlsMatchingGuest(Dispatchers.IO, get(), get(), get<TlsPeerListener>()::openPort) { get<DeviceNames>().forPairing() }
        }
        single<FilePicker> { IosFilePicker() }
        single { SourceResolver(IosPickedFile::restore) }
        single { ResumeCatalog(get(), get(), Dispatchers.IO) }
        viewModel { HistoryViewModel(get(), get()) }
        single {
            val formatter = NSDateFormatter().apply {
                dateStyle = NSDateFormatterShortStyle
                timeStyle = NSDateFormatterShortStyle
            }
            HistoryPlatform(timestamp = { millis ->
                formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(millis / 1000.0))
            })
        }
    },
)
