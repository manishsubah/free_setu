package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.androidKeystoreIdentity
import com.manishsubah.freesetu.core.network.transfer.TlsFileSender
import kotlinx.coroutines.Dispatchers

fun androidAppMode(): AppMode {
    val connector = TlsPeerConnector(Dispatchers.IO) { androidKeystoreIdentity() }
    return AppMode.Connect(connector, TlsFileSender(connector, Dispatchers.IO), AndroidFilePicker)
}
