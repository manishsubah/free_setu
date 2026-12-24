package com.manishsubah.freesetu.feature.transfer

import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.feature.transfer.send.SendViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** For devices that send. The app must also provide a FileSender and a [FilePicker]. */
val sendModule = module { viewModelOf(::SendViewModel) }

/** For devices that receive. The app must also provide a PeerListener. */
val receiveModule = module { viewModelOf(::ReceiveViewModel) }
