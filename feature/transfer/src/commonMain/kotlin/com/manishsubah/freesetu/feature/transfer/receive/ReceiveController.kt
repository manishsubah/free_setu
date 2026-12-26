package com.manishsubah.freesetu.feature.transfer.receive

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.feature.transfer.speed.SpeedMeter
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * After an accept, the first data needs a moment to arrive. After the end, so does the last message to the sender.
 * Listening does not stop in between.
 */
private val PAUSE_BEFORE_STOPPING = 5.seconds

/**
 * Owns the transfer that this device is receiving.
 *
 * It lives as long as its [scope], which is the whole app and not one screen. It listens while a screen is open, and
 * without one only until the running transfer is over.
 */
class ReceiveController(
    private val listener: PeerListener,
    private val pairedDevices: PairedDevices,
    private val scope: CoroutineScope,
    private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) {

    private var speedMeter = SpeedMeter(clock)
    private val asked = MutableStateFlow<Asked?>(null)
    private val _state = MutableStateFlow<ReceiveUiState>(ReceiveUiState.Starting)
    val state: StateFlow<ReceiveUiState> = _state.asStateFlow()

    /** Android can open a new screen before it has closed the old one, so one flag would not be enough. */
    @Volatile private var openScreens = 0
    private var listening: Job? = null
    private var stopping: Job? = null

    fun onScreenOpened() {
        openScreens++
        stopping?.cancel()
        if (listening?.isActive != true) startListening()
    }

    fun onScreenClosed() {
        openScreens--
        if (openScreens > 0) return
        // Nobody can answer any more.
        asked.value?.answer?.complete(false)
        stopping = scope.launch {
            state.map { it.isReceiving }.distinctUntilChanged().collectLatest { isReceiving ->
                if (isReceiving) return@collectLatest
                delay(PAUSE_BEFORE_STOPPING)
                listening?.cancel()
            }
        }
    }

    private fun startListening() {
        val previous = listening
        // The result of the last transfer stays on screen.
        _state.update { if (it is ReceiveUiState.Listening) it else ReceiveUiState.Starting }
        listening = scope.launch {
            // It may still be closing its port.
            previous?.join()
            // An event about the network must not end the measuring, so it takes another way.
            events()
                .onEach { if (it is ListenerEvent.NetworkChanged) onNetworkChanged(it) }
                .filterNot { it is ListenerEvent.NetworkChanged }
                .catch { _state.value = ReceiveUiState.Failed }
                .collectLatest(::onEvent)
            // Otherwise the list of paired devices would keep this coroutine alive.
            cancel()
        }
    }

    private fun CoroutineScope.events(): Flow<ListenerEvent> = flow {
        // Waits for the list. Otherwise a paired phone that connects at once would be refused.
        val senders = pairedNames().stateIn(this@events)
        val trustedKeys = senders.map { it.keys }.stateIn(this@events)
        emitAll(
            listener.listen(trustedKeys) { offer ->
                val name = senders.value[offer.sender]
                name != null && askUser(ReceiveQuestion(name, offer.files))
            }.onEach { event ->
                // Resume skips the offer dialog, even after the receiving process restarted.
                (event as? ListenerEvent.Receiving)?.resumedSender?.let { peer ->
                    updateListening { it.copy(senderName = senders.value[peer]) }
                }
            },
        )
    }

    /** Without the list nobody is trusted. */
    private fun pairedNames(): Flow<Map<KeyFingerprint, String>> = pairedDevices.all()
        .map { devices -> devices.associate { it.key to it.name } }
        .catch { emit(emptyMap()) }

    fun accept(question: ReceiveQuestion) = answer(question, isAccepted = true)

    fun decline(question: ReceiveQuestion) = answer(question, isAccepted = false)

    fun cancelTransfer() = listener.cancelReceiving()

    /** Answers only the offer that was on screen, in case another one has just replaced it. */
    private fun answer(question: ReceiveQuestion, isAccepted: Boolean) {
        asked.value?.takeIf { it.question === question }?.answer?.complete(isAccepted)
    }

    private suspend fun askUser(question: ReceiveQuestion): Boolean {
        if (openScreens == 0) return false
        val current = Asked(question)
        asked.value = current
        updateListening { it.copy(question = question, transfer = null) }
        return try {
            current.answer.await().also { isAccepted ->
                if (isAccepted) updateListening { it.copy(senderName = question.senderName) }
            }
        } finally {
            asked.value = null
            updateListening { it.copy(question = null) }
        }
    }

    private fun onNetworkChanged(event: ListenerEvent.NetworkChanged) =
        updateListening { it.copy(isOnNetwork = event.isOnNetwork) }

    private suspend fun onEvent(event: ListenerEvent) {
        when (event) {
            ListenerEvent.NotAllowed -> _state.value = ReceiveUiState.NotAllowed
            is ListenerEvent.Ready -> _state.update {
                val before = it as? ReceiveUiState.Listening
                ReceiveUiState.Listening(event.port, transfer = before?.transfer, senderName = before?.senderName)
            }
            is ListenerEvent.NetworkChanged -> Unit // Has already been handled in startListening.
            is ListenerEvent.Receiving -> speedMeter.follow(event.progress) { speed ->
                showTransfer(ReceiveStatus.Receiving(event.progress, speed))
            }
            is ListenerEvent.Finished -> {
                speedMeter = SpeedMeter(clock)
                if (event.awaitingResume) {
                    val waiting = ReceiveStatus.Waiting(event.files.first { it.failure != null }.name)
                    showTransfer(waiting)
                    // A new transfer cancels this timer through collectLatest. Never overwrite a new question.
                    delay(60.seconds)
                    if ((_state.value as? ReceiveUiState.Listening)?.transfer !== waiting) return
                }
                // Files that failed come first, so a long list cannot hide them.
                showTransfer(ReceiveStatus.Finished(event.files.sortedBy { it.failure == null }))
            }
        }
    }

    private fun showTransfer(status: ReceiveStatus) = updateListening { it.copy(transfer = status) }

    private fun updateListening(change: (ReceiveUiState.Listening) -> ReceiveUiState.Listening) =
        _state.update { if (it is ReceiveUiState.Listening) change(it) else it }

    private class Asked(val question: ReceiveQuestion) {
        val answer = CompletableDeferred<Boolean>()
    }
}
