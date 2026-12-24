package com.manishsubah.freesetu.feature.transfer.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerConnector
import com.manishsubah.freesetu.feature.transfer.send.SendTarget
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConnectUiState(
    val address: String = "",
    val ownKey: KeyFingerprint? = null,
    val step: ConnectStep = ConnectStep.EnterAddress,
)

sealed interface ConnectStep {
    data object EnterAddress : ConnectStep
    data object InvalidAddress : ConnectStep
    data object PermissionNeeded : ConnectStep
    data object Connecting : ConnectStep

    /** Nothing is trusted yet. The user must compare [key] with the laptop's screen. */
    data class CheckKey(val key: KeyFingerprint) : ConnectStep
    data object NotAccepted : ConnectStep
    data object Unreachable : ConnectStep
    data object Failed : ConnectStep

    /** Both devices accepted each other, so files can be sent to [target]. */
    data class Connected(val target: SendTarget) : ConnectStep
}

class ConnectViewModel(private val connector: PeerConnector) : ViewModel() {

    private val _state = MutableStateFlow(ConnectUiState())
    val state: StateFlow<ConnectUiState> = _state.asStateFlow()

    private var acceptedKey: KeyFingerprint? = null
    private var attempt: Job? = null

    init {
        viewModelScope.launch {
            val key = connector.ownKey()
            _state.update { it.copy(ownKey = key) }
        }
    }

    fun onAddressChange(address: String) {
        attempt?.cancel()
        // A key is accepted for one address only.
        acceptedKey = null
        _state.update { it.copy(address = address, step = ConnectStep.EnterAddress) }
    }

    fun onPermissionDenied() = show(ConnectStep.PermissionNeeded)

    fun onConnect() {
        val address = PeerAddress.parse(_state.value.address) ?: return show(ConnectStep.InvalidAddress)
        attempt?.cancel()
        attempt = viewModelScope.launch {
            show(ConnectStep.Connecting)
            show(
                when (val outcome = connector.connect(address, acceptedKey)) {
                    is ConnectOutcome.Connected ->
                        ConnectStep.Connected(SendTarget(address.toString(), address, outcome.peer))
                    is ConnectOutcome.Problem -> stepFor(outcome)
                },
            )
        }
    }

    fun onKeyMatches(key: KeyFingerprint) {
        acceptedKey = key
        onConnect()
    }

    fun onKeyDiffers() {
        acceptedKey = null
        show(ConnectStep.EnterAddress)
    }

    private fun stepFor(problem: ConnectOutcome.Problem): ConnectStep = when (problem) {
        is ConnectOutcome.UntrustedPeer -> ConnectStep.CheckKey(problem.key)
        ConnectOutcome.NotAcceptedByPeer -> ConnectStep.NotAccepted
        ConnectOutcome.Unreachable -> ConnectStep.Unreachable
        ConnectOutcome.Failed -> ConnectStep.Failed
    }

    private fun show(step: ConnectStep) = _state.update { it.copy(step = step) }
}
