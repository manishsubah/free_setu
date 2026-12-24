package com.manishsubah.freesetu.di

import android.content.Context
import com.manishsubah.freesetu.AndroidFilePicker
import com.manishsubah.freesetu.DeviceRole
import com.manishsubah.freesetu.GoogleCodeScanner
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.OwnKey
import com.manishsubah.freesetu.core.domain.PairingGuest
import com.manishsubah.freesetu.core.domain.PeerConnector
import com.manishsubah.freesetu.core.network.pairing.TlsPairingGuest
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.androidKeystoreIdentity
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import com.manishsubah.freesetu.core.storage.savedPairedDevices
import com.manishsubah.freesetu.feature.devices.devicesModule
import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scanCodeModule
import com.manishsubah.freesetu.feature.settings.settingsModule
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.sendModule
import com.manishsubah.freesetu.ownDevice
import kotlinx.coroutines.Dispatchers
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.bind
import org.koin.dsl.module

/** Call this one on Android: the database needs a [context] to find the app's private folder. */
fun startDependencies(context: Context) {
    startKoin { modules(platformModules() + module { single<Context> { context.applicationContext } }) }
}

internal actual fun platformModules(): List<Module> = listOf(
    sendModule,
    scanCodeModule,
    devicesModule,
    settingsModule,
    module {
        single { DeviceRole.Sends }
        single { TlsPeerConnector(Dispatchers.IO) { androidKeystoreIdentity() } } bind PeerConnector::class
        single<FileSender> { TlsFileSender(connector = get(), ioDispatcher = Dispatchers.IO) }
        single<FilePicker> { AndroidFilePicker }
        single<PairingGuest> { TlsPairingGuest(connector = get(), pairedDevices = get()) { ownDevice(get()) } }
        single<CodeScanner> { GoogleCodeScanner { get() } }
        single { OwnKey { get<PeerConnector>().ownKey() } }
        single { savedPairedDevices(Dispatchers.IO) { get() } }
    },
)
