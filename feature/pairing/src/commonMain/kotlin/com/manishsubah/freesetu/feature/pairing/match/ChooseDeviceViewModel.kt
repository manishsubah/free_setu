package com.manishsubah.freesetu.feature.pairing.match

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingDevice
import com.manishsubah.freesetu.core.domain.WaitingDevices
import com.manishsubah.freesetu.feature.pairing.UserAnswer
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [typedAddress] is null until the user wants to type one. */
data class ChooseDeviceUiState(
    /** Null when discovery failed. Manual pairing is still available. */
    val search: WaitingDevices? = WaitingDevices.Found(emptyList()),
    val typedAddress: String? = null,
    val step: ChooseDeviceStep = ChooseDeviceStep.Ready,
)

sealed interface ChooseDeviceStep {
    data object Ready : ChooseDeviceStep
    data object Connecting : ChooseDeviceStep

    /** Both devices show a code now, and the user must compare them. */
    data class Comparing(val question: MatchingQuestion) : ChooseDeviceStep

    /** The user agreed here, but perhaps not on the other device yet. */
    data object WaitingForAnswer : ChooseDeviceStep
    data class Paired(val deviceName: String) : ChooseDeviceStep

    sealed interface Problem : ChooseDeviceStep
    data object InvalidAddress : Problem
    data object PermissionNeeded : Problem
    data object Declined : Problem
    data object Unreachable : Problem
    data object Failed : Problem
}

/** Turning the phone closes the screen for a moment, and that should not start a new search. */
private val SEARCH_AFTER_CLOSING = 5.seconds

class ChooseDeviceViewModel(private val guest: MatchingGuest, private val discovery: PairingDiscovery) : ViewModel() {

    private val pairing = MutableStateFlow(ChooseDeviceUiState())

    private val attempts = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val search = attempts.flatMapLatest {
        flow<WaitingDevices?> {
            emit(WaitingDevices.Found(emptyList()))
            emitAll(discovery.waitingDevices())
        }.catch { failure ->
            if (failure is CancellationException) throw failure
            emit(null)
        }
    }

    fun retrySearch() = attempts.update { it + 1 }

    /** The search runs only while a screen reads this, because it keeps the Wi-Fi of the phone awake. */
    val state: StateFlow<ChooseDeviceUiState> = combine(pairing, search) { shown, found ->
        shown.copy(search = found)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SEARCH_AFTER_CLOSING), ChooseDeviceUiState())

    private val answer = UserAnswer()
    private var attempt: Job? = null

    fun onChoose(device: WaitingDevice) = pairWith(device.address)

    fun onTypeInstead() = pairing.update { it.copy(typedAddress = "") }

    fun onAddressChange(address: String) {
        attempt?.cancel()
        pairing.value = ChooseDeviceUiState(typedAddress = address)
    }

    fun onPermissionDenied() = show(ChooseDeviceStep.PermissionNeeded)

    fun onConnect() {
        val address = PeerAddress.parse(pairing.value.typedAddress.orEmpty(), usualPort = PeerAddress.DEFAULT_PAIRING_PORT)
            ?.takeIf(PeerAddress::staysLocal)
            ?: return show(ChooseDeviceStep.InvalidAddress)
        pairWith(address)
    }

    private fun pairWith(address: PeerAddress) {
        // The other device allows one try, so a second quick tap would end the first one.
        if (attempt?.isActive == true) return
        attempt = viewModelScope.launch {
            show(ChooseDeviceStep.Connecting)
            val outcome = guest.pair(address) { question ->
                answer.await { show(ChooseDeviceStep.Comparing(question)) }
            }
            show(stepFor(outcome))
        }
    }

    fun onAnswer(isSame: Boolean) {
        // The question may just have been cancelled, and then the result must stay on screen.
        pairing.update { if (it.step is ChooseDeviceStep.Comparing) it.copy(step = ChooseDeviceStep.WaitingForAnswer) else it }
        answer.give(isSame)
    }

    private fun stepFor(outcome: PairingOutcome): ChooseDeviceStep = when (outcome) {
        is PairingOutcome.Paired -> ChooseDeviceStep.Paired(outcome.device.name)
        PairingOutcome.Declined -> ChooseDeviceStep.Declined
        PairingOutcome.CodeNotValid, PairingOutcome.Failed -> ChooseDeviceStep.Failed
        is PairingOutcome.NotConnected -> when (outcome.problem) {
            ConnectOutcome.Unreachable -> ChooseDeviceStep.Unreachable
            // It has another key than a moment ago, or it hung up. Starting again is right for both.
            is ConnectOutcome.UntrustedPeer, ConnectOutcome.NotAcceptedByPeer, ConnectOutcome.Failed ->
                ChooseDeviceStep.Failed
        }
    }

    private fun show(step: ChooseDeviceStep) = pairing.update { it.copy(step = step) }
}
