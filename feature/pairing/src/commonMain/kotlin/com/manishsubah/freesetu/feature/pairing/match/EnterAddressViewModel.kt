package com.manishsubah.freesetu.feature.pairing.match

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.feature.pairing.UserAnswer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EnterAddressUiState(val address: String = "", val step: EnterAddressStep = EnterAddressStep.Ready)

sealed interface EnterAddressStep {
    data object Ready : EnterAddressStep
    data object Connecting : EnterAddressStep

    /** Both devices show a code now, and the user must compare them. */
    data class Comparing(val question: MatchingQuestion) : EnterAddressStep

    /** The user agreed here, but perhaps not on the laptop yet. */
    data object WaitingForAnswer : EnterAddressStep
    data class Paired(val deviceName: String) : EnterAddressStep

    sealed interface Problem : EnterAddressStep
    data object InvalidAddress : Problem
    data object PermissionNeeded : Problem
    data object Declined : Problem
    data object Unreachable : Problem
    data object Failed : Problem
}

class EnterAddressViewModel(private val guest: MatchingGuest) : ViewModel() {

    private val _state = MutableStateFlow(EnterAddressUiState())
    val state: StateFlow<EnterAddressUiState> = _state.asStateFlow()

    private val answer = UserAnswer()
    private var attempt: Job? = null

    fun onAddressChange(address: String) {
        attempt?.cancel()
        _state.value = EnterAddressUiState(address)
    }

    fun onPermissionDenied() = show(EnterAddressStep.PermissionNeeded)

    fun onConnect() {
        // The laptop allows one try, so a second quick press would end the first one.
        if (attempt?.isActive == true) return
        val address = PeerAddress.parse(_state.value.address, usualPort = PeerAddress.DEFAULT_PAIRING_PORT)
            ?: return show(EnterAddressStep.InvalidAddress)
        attempt = viewModelScope.launch {
            show(EnterAddressStep.Connecting)
            val outcome = guest.pair(address) { question ->
                answer.await { show(EnterAddressStep.Comparing(question)) }
            }
            show(stepFor(outcome))
        }
    }

    fun onAnswer(isSame: Boolean) {
        // The question may just have been cancelled, and then the result must stay on screen.
        _state.update { if (it.step is EnterAddressStep.Comparing) it.copy(step = EnterAddressStep.WaitingForAnswer) else it }
        answer.give(isSame)
    }

    private fun stepFor(outcome: PairingOutcome): EnterAddressStep = when (outcome) {
        is PairingOutcome.Paired -> EnterAddressStep.Paired(outcome.device.name)
        PairingOutcome.Declined -> EnterAddressStep.Declined
        PairingOutcome.CodeNotValid, PairingOutcome.Failed -> EnterAddressStep.Failed
        is PairingOutcome.NotConnected -> when (outcome.problem) {
            ConnectOutcome.Unreachable -> EnterAddressStep.Unreachable
            // It has another key than a moment ago, or it hung up. Starting again is right for both.
            is ConnectOutcome.UntrustedPeer, ConnectOutcome.NotAcceptedByPeer, ConnectOutcome.Failed ->
                EnterAddressStep.Failed
        }
    }

    private fun show(step: EnterAddressStep) = _state.update { it.copy(step = step) }
}
