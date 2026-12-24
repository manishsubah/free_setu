package com.manishsubah.freesetu.feature.pairing.show

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.feature.pairing.UserAnswer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

sealed interface ShowCodeUiState {
    data object Preparing : ShowCodeUiState
    data class ShowingCode(val invitation: PairingInvitation) : ShowCodeUiState

    /** A device has used the code. Nothing is saved until the user agrees. */
    data class Asking(val request: PairingRequest) : ShowCodeUiState
    data object Saving : ShowCodeUiState
    data class Paired(val deviceName: String) : ShowCodeUiState

    sealed interface Problem : ShowCodeUiState
    data object Declined : Problem
    data object Expired : Problem
    data object NoNetwork : Problem
    data object Failed : Problem
}

/** Pairing is possible only while this exists, so leaving the screen makes the code useless. */
class ShowCodeViewModel(
    private val host: PairingHost,
    private val receivingPort: Int,
) : ViewModel() {

    private val _state = MutableStateFlow<ShowCodeUiState>(ShowCodeUiState.Preparing)
    val state: StateFlow<ShowCodeUiState> = _state.asStateFlow()

    private val answer = UserAnswer()
    private var inviting: Job? = null

    init {
        invite()
    }

    fun onNewCode() = invite()

    fun onAnswer(isAccepted: Boolean) {
        // The question may just have timed out, and then the result must stay on screen.
        _state.update { if (it is ShowCodeUiState.Asking) ShowCodeUiState.Saving else it }
        answer.give(isAccepted)
    }

    private fun invite() {
        inviting?.cancel()
        _state.value = ShowCodeUiState.Preparing
        inviting = host.invite(receivingPort) { request ->
            answer.await { _state.value = ShowCodeUiState.Asking(request) }
        }
            .onEach { _state.value = stateFor(it) }
            .catch { _state.value = ShowCodeUiState.Failed }
            .launchIn(viewModelScope)
    }

    private fun stateFor(event: PairingEvent): ShowCodeUiState = when (event) {
        is PairingEvent.Ready -> ShowCodeUiState.ShowingCode(event.invitation)
        is PairingEvent.Paired -> ShowCodeUiState.Paired(event.device.name)
        PairingEvent.Declined -> ShowCodeUiState.Declined
        PairingEvent.Expired -> ShowCodeUiState.Expired
        PairingEvent.NoNetwork -> ShowCodeUiState.NoNetwork
        PairingEvent.Failed -> ShowCodeUiState.Failed
    }
}
