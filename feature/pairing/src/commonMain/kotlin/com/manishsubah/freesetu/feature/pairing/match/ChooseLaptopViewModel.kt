package com.manishsubah.freesetu.feature.pairing.match

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingLaptop
import com.manishsubah.freesetu.core.domain.WaitingLaptops
import com.manishsubah.freesetu.feature.pairing.UserAnswer
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [typedAddress] is null until the user wants to type one. */
data class ChooseLaptopUiState(
    val search: WaitingLaptops = WaitingLaptops.Found(emptyList()),
    val typedAddress: String? = null,
    val step: ChooseLaptopStep = ChooseLaptopStep.Ready,
)

sealed interface ChooseLaptopStep {
    data object Ready : ChooseLaptopStep
    data object Connecting : ChooseLaptopStep

    /** Both devices show a code now, and the user must compare them. */
    data class Comparing(val question: MatchingQuestion) : ChooseLaptopStep

    /** The user agreed here, but perhaps not on the laptop yet. */
    data object WaitingForAnswer : ChooseLaptopStep
    data class Paired(val deviceName: String) : ChooseLaptopStep

    sealed interface Problem : ChooseLaptopStep
    data object InvalidAddress : Problem
    data object PermissionNeeded : Problem
    data object Declined : Problem
    data object Unreachable : Problem
    data object Failed : Problem
}

/** Turning the phone closes the screen for a moment, and that should not start a new search. */
private val SEARCH_AFTER_CLOSING = 5.seconds

class ChooseLaptopViewModel(private val guest: MatchingGuest, private val discovery: PairingDiscovery) : ViewModel() {

    private val pairing = MutableStateFlow(ChooseLaptopUiState())

    /** The search runs only while a screen reads this, because it keeps the Wi-Fi of the phone awake. */
    val state: StateFlow<ChooseLaptopUiState> = combine(pairing, discovery.waitingLaptops()) { shown, found ->
        shown.copy(search = found)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SEARCH_AFTER_CLOSING), ChooseLaptopUiState())

    private val answer = UserAnswer()
    private var attempt: Job? = null

    fun onChoose(laptop: WaitingLaptop) = pairWith(laptop.address)

    fun onTypeInstead() = pairing.update { it.copy(typedAddress = "") }

    fun onAddressChange(address: String) {
        attempt?.cancel()
        pairing.value = ChooseLaptopUiState(typedAddress = address)
    }

    fun onPermissionDenied() = show(ChooseLaptopStep.PermissionNeeded)

    fun onConnect() {
        val address = PeerAddress.parse(pairing.value.typedAddress.orEmpty(), usualPort = PeerAddress.DEFAULT_PAIRING_PORT)
            ?: return show(ChooseLaptopStep.InvalidAddress)
        pairWith(address)
    }

    private fun pairWith(address: PeerAddress) {
        // The laptop allows one try, so a second quick tap would end the first one.
        if (attempt?.isActive == true) return
        attempt = viewModelScope.launch {
            show(ChooseLaptopStep.Connecting)
            val outcome = guest.pair(address) { question ->
                answer.await { show(ChooseLaptopStep.Comparing(question)) }
            }
            show(stepFor(outcome))
        }
    }

    fun onAnswer(isSame: Boolean) {
        // The question may just have been cancelled, and then the result must stay on screen.
        pairing.update { if (it.step is ChooseLaptopStep.Comparing) it.copy(step = ChooseLaptopStep.WaitingForAnswer) else it }
        answer.give(isSame)
    }

    private fun stepFor(outcome: PairingOutcome): ChooseLaptopStep = when (outcome) {
        is PairingOutcome.Paired -> ChooseLaptopStep.Paired(outcome.device.name)
        PairingOutcome.Declined -> ChooseLaptopStep.Declined
        PairingOutcome.CodeNotValid, PairingOutcome.Failed -> ChooseLaptopStep.Failed
        is PairingOutcome.NotConnected -> when (outcome.problem) {
            ConnectOutcome.Unreachable -> ChooseLaptopStep.Unreachable
            // It has another key than a moment ago, or it hung up. Starting again is right for both.
            is ConnectOutcome.UntrustedPeer, ConnectOutcome.NotAcceptedByPeer, ConnectOutcome.Failed ->
                ChooseLaptopStep.Failed
        }
    }

    private fun show(step: ChooseLaptopStep) = pairing.update { it.copy(step = step) }
}
