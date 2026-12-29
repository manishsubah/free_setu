package com.manishsubah.freesetu.feature.transfer

import com.manishsubah.freesetu.feature.transfer.receive.ReceiveController
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.feature.transfer.send.ResumeCatalog
import com.manishsubah.freesetu.feature.transfer.send.SendController
import com.manishsubah.freesetu.feature.transfer.send.SendViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Sending. The app must also provide a FileSender and a [FilePicker]. */
fun sendModule(reviewDispatcher: CoroutineDispatcher) = module {
    single { SendController(get(), get(), appScope(), catalog = get(), reviewDispatcher = reviewDispatcher) }
    viewModel { SendViewModel(get()) }
}

/** Receiving. The app must also provide a PeerListener. */
val receiveModule = module {
    single { ReceiveController(get(), get(), appScope()) }
    viewModel { ReceiveViewModel(get()) }
}

/** Needs both modules above. */
val runningTransfersModule = module {
    single { RunningTransfers(get<SendController>().state, get<ReceiveController>().state) }
}

/** Like the scope of a view model, but it ends only with the app. */
private fun appScope() = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
