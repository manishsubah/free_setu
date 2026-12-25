package com.manishsubah.freesetu.feature.transfer

import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.feature.transfer.send.SendViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Sending. The app must also provide a FileSender and a [FilePicker]. */
val sendModule = module { viewModel { SendViewModel(get(), get()) } }

/** Receiving. The app must also provide a PeerListener. */
val receiveModule = module { viewModel { ReceiveViewModel(get(), get()) } }
