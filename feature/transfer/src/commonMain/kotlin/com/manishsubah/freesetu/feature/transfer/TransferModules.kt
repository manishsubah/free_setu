package com.manishsubah.freesetu.feature.transfer

import com.manishsubah.freesetu.feature.transfer.connect.ConnectViewModel
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** For devices that send. The app must also provide a PeerConnector, a FileSender and a [FilePicker]. */
val sendModule = module { viewModelOf(::ConnectViewModel) }

/** For devices that receive. The app must also provide a PeerListener. */
val receiveModule = module { viewModelOf(::ReceiveViewModel) }
