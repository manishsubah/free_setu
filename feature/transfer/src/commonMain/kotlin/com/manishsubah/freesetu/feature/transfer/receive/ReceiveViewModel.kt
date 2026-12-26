package com.manishsubah.freesetu.feature.transfer.receive

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.StateFlow

/** Connects the screens to the [controller], which outlives them, and tells it whether there is a screen. */
class ReceiveViewModel(private val controller: ReceiveController) : ViewModel() {

    val state: StateFlow<ReceiveUiState> = controller.state

    init {
        controller.onScreenOpened()
    }

    fun onAccept(question: ReceiveQuestion) = controller.accept(question)

    fun onDecline(question: ReceiveQuestion) = controller.decline(question)

    fun onCancel() = controller.cancelTransfer()

    override fun onCleared() = controller.onScreenClosed()
}
