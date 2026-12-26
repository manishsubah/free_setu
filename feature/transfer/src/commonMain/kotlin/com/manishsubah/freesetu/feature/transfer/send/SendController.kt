package com.manishsubah.freesetu.feature.transfer.send

import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.ResumableFileSender
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.feature.transfer.speed.SpeedMeter
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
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
    private val catalog: ResumeCatalog? = null,
) {

    private val _state = MutableStateFlow(SendUiState())
    val state: StateFlow<SendUiState> = _state.asStateFlow()

    private var lastFiles: List<FileSource> = emptyList()
    private var sending: Job? = null
    private var resumeId: String? = null
    private var peers = emptySet<KeyFingerprint>()
    private var loading: Job? = null
    private val _pending = MutableStateFlow<List<PendingSend>>(emptyList())
    val pending = _pending.asStateFlow()

    fun refresh() {
        val saved = catalog ?: return
        loading?.cancel()
        loading = scope.launch {
            try {
                _pending.value = saved.list(peers)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _pending.value = emptyList()
            }
        }
    }

    fun forget(id: String) {
        val target = state.value.target ?: return
        if (state.value.step is SendStep.Running) return
        scope.launch {
            try {
                catalog?.forget(target.key, id)
                if (resumeId == id && state.value.target == target && state.value.step !is SendStep.Running) {
                    resumeId = null
                    show(SendStep.Ready())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (state.value.target == target) show(SendStep.ResumeUnavailable)
            }
            refresh()
        }
    }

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
                peers = keys
                refresh()
                if (_state.value.target?.key in removed) forgetTarget()
            }
            .catch { /* An unreadable list removes nothing. The Devices screen reports the problem. */ }
            .launchIn(scope)
    }

    private fun forgetTarget() {
        sending?.cancel()
        resumeId = null
        lastFiles = emptyList()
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
        resumeId = null
        lastFiles = emptyList()
        _state.value = SendUiState(target)
    }

    private fun openWithShared(target: SendTarget, files: List<FileSource>) {
        val isTooMany = files.size > MAX_FILES_PER_TRANSFER
        resumeId = null
        lastFiles = if (isTooMany) emptyList() else files
        _state.value = SendUiState(target, if (isTooMany) SendStep.TooManyFiles else SendStep.ReadyToSend)
    }

    fun reportPermissionDenied() = _state.update {
        val hasFiles = it.step == SendStep.ReadyToSend || it.step == SendStep.PermissionNeeded(hasFiles = true)
        it.copy(step = SendStep.PermissionNeeded(hasFiles))
    }

    fun send(files: List<FileSource>) {
        if (files.size > MAX_FILES_PER_TRANSFER) return show(SendStep.TooManyFiles)
        resumeId = null
        lastFiles = files
        sendAgain()
    }

    /** Sends the files that are already known, so the user does not have to choose them twice. */
    fun sendAgain() = start(resumeId, null)

    fun resume(id: String, picked: List<FileSource>? = null) {
        if (state.value.step is SendStep.Running) return
        start(id, picked)
    }

    private fun start(id: String?, picked: List<FileSource>?) {
        val target = _state.value.target ?: return
        if (id == null && lastFiles.isEmpty()) return
        sending?.cancel()
        resumeId = id
        sending = scope.launch {
            show(SendStep.OpeningFiles)
            val events = if (id == null) {
                sender.send(target.addresses, target.key, lastFiles)
            } else {
                val batch = try {
                    catalog?.find(target.key, id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (batch == null || sender !is ResumableFileSender) {
                    refresh()
                    return@launch show(SendStep.ResumeUnavailable)
                }
                val files = catalog?.sources(batch, picked)
                    ?: return@launch show(SendStep.NeedsOriginals(id, mismatch = picked != null))
                sender.resume(target.addresses, target.key, id, files)
            }
            var speedMeter = SpeedMeter(clock)
            events.collectLatest { event ->
                when (event) {
                    is SendEvent.Reconnecting -> {
                        val previous = state.value.step
                        val progress = (previous as? SendStep.Sending)?.progress
                            ?: (previous as? SendStep.Reconnecting)?.progress
                        speedMeter = SpeedMeter(clock)
                        show(SendStep.Reconnecting(event.attempt, event.limit, event.repairing, progress))
                    }
                    is SendEvent.WaitingForAnswer -> show(SendStep.WaitingForAnswer(event.fileNames))
                    is SendEvent.Sending -> speedMeter.follow(event.progress) { speed ->
                        show(SendStep.Sending(event.progress, speed))
                    }
                    is SendEvent.Finished -> {
                        show(SendStep.Ready(event.outcome.withProblemsFirst()))
                        refresh()
                    }
                }
            }
        }
    }

    fun cancelTransfer() {
        // The notification can still show Cancel when the transfer has just ended.
        if (_state.value.step !is SendStep.Running) return
        sending?.cancel()
        show(SendStep.Cancelled)
        sending?.invokeOnCompletion { scope.launch { refresh() } }
    }

    /** So a long list cannot hide the files that failed. */
    private fun SendOutcome.withProblemsFirst() =
        if (this is SendOutcome.Done) SendOutcome.Done(files.sortedBy { it.problem == null }) else this

    private fun show(step: SendStep) = _state.update { it.copy(step = step) }
}
