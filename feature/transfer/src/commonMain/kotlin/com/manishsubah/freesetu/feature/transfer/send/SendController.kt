package com.manishsubah.freesetu.feature.transfer.send

import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.feature.transfer.speed.SpeedMeter
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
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

/**
 * Owns the transfer that this device is sending.
 *
 * It lives as long as its [scope], which is the whole app and not one screen. So a transfer goes on when Android
 * destroys the screen, and is still there when the screen opens again.
 */
class SendController(
    private val sender: FileSender,
    private val pairedDevices: PairedDevices,
    private val scope: CoroutineScope,
    private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {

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
            .launchIn(scope)
    }

    private fun forgetTarget() {
        sending?.cancel()
        _state.update { SendUiState(sharedFiles = it.sharedFiles) }
    }

    /** Another app has shared these [files]. They wait until the user opens a device. */
    fun share(files: List<FileSource>) = _state.update { it.copy(sharedFiles = files) }

    fun forgetShared() = _state.update { it.copy(sharedFiles = emptyList()) }

    /**
     * Only one transfer runs at a time, so a running one stays on screen until it is over. Its result stays too, but
     * not a connection problem, because pairing again may have solved it.
     */
    fun open(target: SendTarget) {
        val current = _state.value
        if (current.step is SendStep.Running) return
        if (current.sharedFiles.isNotEmpty()) return openWithShared(target, current.sharedFiles)
        val hasResult = current.step is SendStep.Ready && current.step.lastResult !is SendOutcome.NotConnected
        if (current.target == target && hasResult) return
        lastFiles = emptyList()
        _state.value = SendUiState(target)
    }

    private fun openWithShared(target: SendTarget, files: List<FileSource>) {
        val isTooMany = files.size > MAX_FILES_PER_TRANSFER
        lastFiles = if (isTooMany) emptyList() else files
        _state.value = SendUiState(target, if (isTooMany) SendStep.TooManyFiles else SendStep.ReadyToSend)
    }

    fun reportPermissionDenied() = _state.update {
        val hasFiles = it.step == SendStep.ReadyToSend || it.step == SendStep.PermissionNeeded(hasFiles = true)
        it.copy(step = SendStep.PermissionNeeded(hasFiles))
    }

    fun send(files: List<FileSource>) {
        if (files.size > MAX_FILES_PER_TRANSFER) return show(SendStep.TooManyFiles)
        lastFiles = files
        sendAgain()
    }

    /** Sends the files that are already known, so the user does not have to choose them twice. */
    fun sendAgain() {
        val target = _state.value.target ?: return
        if (lastFiles.isEmpty()) return
        sending?.cancel()
        sending = scope.launch {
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

    fun cancelTransfer() {
        // The notification can still show Cancel when the transfer has just ended.
        if (_state.value.step !is SendStep.Running) return
        sending?.cancel()
        show(SendStep.Cancelled)
    }

    /** So a long list cannot hide the files that failed. */
    private fun SendOutcome.withProblemsFirst() =
        if (this is SendOutcome.Done) SendOutcome.Done(files.sortedBy { it.problem == null }) else this

    private fun show(step: SendStep) = _state.update { it.copy(step = step) }
}
