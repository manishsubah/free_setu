package com.manishsubah.freesetu.feature.transfer.send

import androidx.lifecycle.ViewModel
import com.manishsubah.freesetu.core.domain.FileSource
import kotlinx.coroutines.flow.StateFlow

/** Connects the screens to the [controller], which outlives them. */
class SendViewModel(private val controller: SendController) : ViewModel() {

    val state: StateFlow<SendUiState> = controller.state

    val pending = controller.pending

    fun refresh() = controller.refresh()

    fun onResume(id: String, picked: List<FileSource>? = null) = controller.resume(id, picked)

    fun onForget(id: String) = controller.forget(id)

    fun onOpen(target: SendTarget) = controller.open(target)

    fun onPermissionDenied() = controller.reportPermissionDenied()

    fun onFilesPicked(files: List<FileSource>) = controller.review(files)

    fun onDiscardSelection() = controller.discardSelection()

    fun onTryAgain() = controller.sendAgain()

    fun onCancel() = controller.cancelTransfer()

    fun onForgetShared() = controller.forgetShared()

    /** Android lets the app read shared files only while its screen exists. */
    override fun onCleared() = controller.forgetShared()
}
