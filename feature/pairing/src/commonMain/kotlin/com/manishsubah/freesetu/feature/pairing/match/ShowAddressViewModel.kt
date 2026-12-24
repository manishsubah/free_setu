package com.manishsubah.freesetu.feature.pairing.match

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.MatchingEvent
import com.manishsubah.freesetu.core.domain.MatchingHost
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.feature.pairing.UserAnswer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

sealed interface ShowAddressUiState {
    data object Preparing : ShowAddressUiState
    data class WaitingForDevice(val ownName: String, val addresses: List<PeerAddress>) : ShowAddressUiState

    /** Both devices show a code now, and the user must compare them. */
    data class Comparing(val question: MatchingQuestion) : ShowAddressUiState

    /** The user agreed here, but perhaps not on the other device yet. */
    data object WaitingForAnswer : ShowAddressUiState
    data class Paired(val deviceName: String) : ShowAddressUiState

    sealed interface Problem : ShowAddressUiState
    data object Declined : Problem
    data object Expired : Problem
    data object NoNetwork : Problem
    data object Failed : Problem
}

/** Pairing is possible only while this exists, so leaving the screen closes the port. */
class ShowAddressViewModel(
    private val host: MatchingHost,
    private val receivingPort: Int,
) : ViewModel() {

    private val _state = MutableStateFlow<ShowAddressUiState>(ShowAddressUiState.Preparing)
    val state: StateFlow<ShowAddressUiState> = _state.asStateFlow()

    private val answer = UserAnswer()
    private var waiting: Job? = null

    init {
        waitForDevice()
    }

    fun onTryAgain() = waitForDevice()

    fun onAnswer(isSame: Boolean) {
        // The question may just have been cancelled, and then the result must stay on screen.
        _state.update { if (it is ShowAddressUiState.Comparing) ShowAddressUiState.WaitingForAnswer else it }
        answer.give(isSame)
    }

    private fun waitForDevice() {
        waiting?.cancel()
        _state.value = ShowAddressUiState.Preparing
        waiting = host.waitForGuest(receivingPort) { question ->
            answer.await { _state.value = ShowAddressUiState.Comparing(question) }
        }
            .onEach { _state.value = stateFor(it) }
            .catch { _state.value = ShowAddressUiState.Failed }
            .launchIn(viewModelScope)
    }

    private fun stateFor(event: MatchingEvent): ShowAddressUiState = when (event) {
        is MatchingEvent.Ready -> ShowAddressUiState.WaitingForDevice(event.ownName.value, event.addresses)
        is MatchingEvent.Ended -> when (val result = event.result) {
            is PairingEvent.Paired -> ShowAddressUiState.Paired(result.device.name)
            PairingEvent.Declined -> ShowAddressUiState.Declined
            PairingEvent.Expired -> ShowAddressUiState.Expired
            PairingEvent.NoNetwork -> ShowAddressUiState.NoNetwork
            PairingEvent.Failed -> ShowAddressUiState.Failed
        }
    }
}
