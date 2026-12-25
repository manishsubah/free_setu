package com.manishsubah.freesetu.feature.transfer.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.speed.SpeedMeter
import com.manishsubah.freesetu.feature.transfer.speed.TransferSpeed
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A device whose [key] the user already trusts. Files go to that key only, whoever answers at the [addresses]. */
data class SendTarget(val name: String, val addresses: List<PeerAddress>, val key: KeyFingerprint)

/** [target] is null until a device has been chosen. */
data class SendUiState(val target: SendTarget? = null, val step: SendStep = SendStep.Ready())

sealed interface SendStep {
    data class Ready(val lastResult: SendOutcome? = null) : SendStep
    data object PermissionNeeded : SendStep
    data object TooManyFiles : SendStep
    data object Cancelled : SendStep

    sealed interface Running : SendStep
    data object OpeningFiles : Running
    data class WaitingForAnswer(val fileNames: List<String>) : Running
    data class Sending(val progress: TransferProgress, val speed: TransferSpeed? = null) : Running
}

class SendViewModel(
    private val sender: FileSender,
    private val pairedDevices: PairedDevices,
    private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : ViewModel() {

    private val _state = MutableStateFlow(SendUiState())
    val state: StateFlow<SendUiState> = _state.asStateFlow()

    private var lastFiles: List<FileSource> = emptyList()
    private var sending: Job? = null

    init {
        stopWhenTheDeviceIsRemoved()
    }

    private fun stopWhenTheDeviceIsRemoved() {
        var pairedKeys = emptySet<KeyFingerprint>()
        pairedDevices.all()
            .onEach { devices ->
                val keys = devices.map { it.key }.toSet()
                // Not simply "is missing": a device that was paired a moment ago may not be in this list yet.
                val removed = pairedKeys - keys
                pairedKeys = keys
                if (_state.value.target?.key in removed) forgetTarget()
            }
            .catch { /* An unreadable list removes nothing. The Devices screen reports the problem. */ }
            .launchIn(viewModelScope)
    }

    private fun forgetTarget() {
        sending?.cancel()
        _state.value = SendUiState()
    }

    /**
     * Only one transfer runs at a time, so a running one stays on screen until it is over. Its result stays too, but
     * not a connection problem, because pairing again may have solved it.
     */
    fun onOpen(target: SendTarget) {
        val current = _state.value
        val hasResult = current.step is SendStep.Ready && current.step.lastResult !is SendOutcome.NotConnected
        if (current.step is SendStep.Running || (current.target == target && hasResult)) return
        lastFiles = emptyList()
        _state.value = SendUiState(target)
    }

    fun onPermissionDenied() = show(SendStep.PermissionNeeded)

    fun onFilesPicked(files: List<FileSource>) {
        if (files.size > MAX_FILES_PER_TRANSFER) return show(SendStep.TooManyFiles)
        lastFiles = files
        send()
    }

    /** Sends the same files, so the user does not have to choose them twice. */
    fun onTryAgain() = send()

    fun onCancel() {
        sending?.cancel()
        show(SendStep.Cancelled)
    }

    private fun send() {
        val target = _state.value.target ?: return
        if (lastFiles.isEmpty()) return
        sending?.cancel()
        sending = viewModelScope.launch {
            show(SendStep.OpeningFiles)
            val speedMeter = SpeedMeter(clock)
            sender.send(target.addresses, target.key, lastFiles).collectLatest { event ->
                when (event) {
                    is SendEvent.WaitingForAnswer -> show(SendStep.WaitingForAnswer(event.fileNames))
                    is SendEvent.Sending -> speedMeter.follow(event.progress) { speed ->
                        show(SendStep.Sending(event.progress, speed))
                    }
                    is SendEvent.Finished -> show(SendStep.Ready(event.outcome.withProblemsFirst()))
                }
            }
        }
    }

    /** So a long list cannot hide the files that failed. */
    private fun SendOutcome.withProblemsFirst() =
        if (this is SendOutcome.Done) SendOutcome.Done(files.sortedBy { it.problem == null }) else this

    private fun show(step: SendStep) = _state.update { it.copy(step = step) }
}
