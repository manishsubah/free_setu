package com.manishsubah.freesetu

import com.manishsubah.freesetu.core.domain.APP_NAME
import com.manishsubah.freesetu.core.network.tls.TlsPeerListener
import com.manishsubah.freesetu.core.network.tls.createSelfSignedIdentity
import com.manishsubah.freesetu.core.storage.FolderSink
import kotlinx.coroutines.Dispatchers
import java.nio.file.Path

fun desktopAppMode(): AppMode {
    val saveFolder = Path.of(System.getProperty("user.home"), "Downloads", APP_NAME)
    // The laptop gets a new key each time it starts. Phase 4 saves it.
    return AppMode.Receive(TlsPeerListener(Dispatchers.IO, FolderSink(saveFolder)) { createSelfSignedIdentity() })
}
