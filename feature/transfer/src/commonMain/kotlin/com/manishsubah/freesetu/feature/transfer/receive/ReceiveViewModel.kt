package com.manishsubah.freesetu.feature.transfer.receive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.TransferProgress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

sealed interface ReceiveUiState {
    data object Starting : ReceiveUiState
    data object Failed : ReceiveUiState

    data class Listening(
        val ownKey: KeyFingerprint,
        val addresses: List<PeerAddress>,
        val keyToCheck: KeyFingerprint? = null,
        val isPhoneConnected: Boolean = false,
        val offer: List<FileOffer>? = null,
        val transfer: ReceiveStatus? = null,
    ) : ReceiveUiState
}

sealed interface ReceiveStatus {
    data class Receiving(val progress: TransferProgress) : ReceiveStatus
    data class Finished(val files: List<ReceivedFile>) : ReceiveStatus
}

class ReceiveViewModel(listener: PeerListener) : ViewModel() {

    private val acceptedKeys = MutableStateFlow(emptySet<KeyFingerprint>())
    private val question = MutableStateFlow<Question?>(null)
    private val _state = MutableStateFlow<ReceiveUiState>(ReceiveUiState.Starting)
    val state: StateFlow<ReceiveUiState> = _state.asStateFlow()

    init {
        listener.listen(isTrusted = { it in acceptedKeys.value }, shouldAccept = ::askUser)
            .onEach(::onEvent)
            .catch { _state.value = ReceiveUiState.Failed }
            .launchIn(viewModelScope)
    }

    fun onAllow(key: KeyFingerprint) {
        acceptedKeys.update { it + key }
        closeQuestion()
    }

    fun onRefuse() = closeQuestion()

    fun onAcceptFiles(offer: List<FileOffer>) = answer(offer, isAccepted = true)

    fun onDeclineFiles(offer: List<FileOffer>) = answer(offer, isAccepted = false)

    /** Answers only the offer that was on screen, in case another one has just replaced it. */
    private fun answer(offer: List<FileOffer>, isAccepted: Boolean) {
        question.value?.takeIf { it.offer === offer }?.answer?.complete(isAccepted)
    }

    private suspend fun askUser(offer: List<FileOffer>): Boolean {
        val asked = Question(offer)
        question.value = asked
        updateListening { it.copy(offer = offer, transfer = null) }
        return try {
            asked.answer.await()
        } finally {
            question.value = null
            updateListening { it.copy(offer = null) }
        }
    }

    private fun onEvent(event: ListenerEvent) {
        when (event) {
            is ListenerEvent.Ready -> _state.value = ReceiveUiState.Listening(event.ownKey, event.addresses)
            // Keep the first question on screen. Otherwise a stranger could swap the key just before the user
            // presses Allow.
            is ListenerEvent.Refused -> updateListening { it.copy(keyToCheck = it.keyToCheck ?: event.key) }
            is ListenerEvent.Connected -> updateListening { it.copy(isPhoneConnected = true) }
            is ListenerEvent.Receiving -> showTransfer(ReceiveStatus.Receiving(event.progress))
            is ListenerEvent.Finished -> {
                // Files that failed come first, so a long list cannot hide them.
                showTransfer(ReceiveStatus.Finished(event.files.sortedBy { it.failure == null }))
            }
        }
    }

    private fun showTransfer(status: ReceiveStatus) = updateListening { it.copy(transfer = status) }

    private fun closeQuestion() = updateListening { it.copy(keyToCheck = null) }

    private fun updateListening(change: (ReceiveUiState.Listening) -> ReceiveUiState.Listening) =
        _state.update { if (it is ReceiveUiState.Listening) change(it) else it }

    private class Question(val offer: List<FileOffer>) {
        val answer = CompletableDeferred<Boolean>()
    }
}
