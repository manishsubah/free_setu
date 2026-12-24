package com.manishsubah.freesetu.feature.transfer.receive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.TransferProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

sealed interface ReceiveUiState {
    data object Starting : ReceiveUiState
    data object Failed : ReceiveUiState

    /** The user must first allow this app to use the local network. */
    data object NotAllowed : ReceiveUiState

    data class Listening(
        val port: Int,
        val isOnNetwork: Boolean = true,
        val question: ReceiveQuestion? = null,
        val transfer: ReceiveStatus? = null,
    ) : ReceiveUiState
}

/** Asks whether to accept the [files] from the device with this name. */
data class ReceiveQuestion(val senderName: String, val files: List<FileOffer>)

sealed interface ReceiveStatus {
    data class Receiving(val progress: TransferProgress) : ReceiveStatus
    data class Finished(val files: List<ReceivedFile>) : ReceiveStatus
}

class ReceiveViewModel(
    private val listener: PeerListener,
    private val pairedDevices: PairedDevices,
) : ViewModel() {

    private val asked = MutableStateFlow<Asked?>(null)
    private val _state = MutableStateFlow<ReceiveUiState>(ReceiveUiState.Starting)
    val state: StateFlow<ReceiveUiState> = _state.asStateFlow()

    init {
        flow {
            // Waits for the list. Otherwise a paired phone that connects at once would be refused.
            val senders = pairedNames().stateIn(viewModelScope)
            val trustedKeys = senders.map { it.keys }.stateIn(viewModelScope)
            emitAll(
                listener.listen(trustedKeys) { offer ->
                    val name = senders.value[offer.sender]
                    name != null && askUser(ReceiveQuestion(name, offer.files))
                },
            )
        }
            .onEach(::onEvent)
            .catch { _state.value = ReceiveUiState.Failed }
            .launchIn(viewModelScope)
    }

    /** Without the list nobody is trusted. */
    private fun pairedNames(): Flow<Map<KeyFingerprint, String>> = pairedDevices.all()
        .map { devices -> devices.associate { it.key to it.name } }
        .catch { emit(emptyMap()) }

    fun onAccept(question: ReceiveQuestion) = answer(question, isAccepted = true)

    fun onDecline(question: ReceiveQuestion) = answer(question, isAccepted = false)

    /** Answers only the offer that was on screen, in case another one has just replaced it. */
    private fun answer(question: ReceiveQuestion, isAccepted: Boolean) {
        asked.value?.takeIf { it.question === question }?.answer?.complete(isAccepted)
    }

    private suspend fun askUser(question: ReceiveQuestion): Boolean {
        val current = Asked(question)
        asked.value = current
        updateListening { it.copy(question = question, transfer = null) }
        return try {
            current.answer.await()
        } finally {
            asked.value = null
            updateListening { it.copy(question = null) }
        }
    }

    private fun onEvent(event: ListenerEvent) {
        when (event) {
            ListenerEvent.NotAllowed -> _state.value = ReceiveUiState.NotAllowed
            is ListenerEvent.Ready -> _state.value = ReceiveUiState.Listening(event.port)
            is ListenerEvent.NetworkChanged -> updateListening { it.copy(isOnNetwork = event.isOnNetwork) }
            is ListenerEvent.Receiving -> showTransfer(ReceiveStatus.Receiving(event.progress))
            is ListenerEvent.Finished -> {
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
