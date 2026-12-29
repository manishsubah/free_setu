package com.manishsubah.freesetu.feature.pairing.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.PairingGuest
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingOutcome
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ScanCodeUiState {
    data object Ready : ScanCodeUiState
    data object Scanning : ScanCodeUiState

    /** Connecting, and then waiting for the user of the other device. */
    data object Pairing : ScanCodeUiState
    data class Paired(val deviceName: String) : ScanCodeUiState

    sealed interface Problem : ScanCodeUiState
    data object PermissionNeeded : Problem
    data object CameraDenied : Problem
    data object ScannerUnavailable : Problem

    /** The code belongs to something else than this app. */
    data object OtherCode : Problem
    data object CodeNotValid : Problem
    data object Declined : Problem
    data object Unreachable : Problem

    /** Another device answered at the address in the code. This could be an attacker. */
    data object WrongDevice : Problem
    data object Failed : Problem
}

class ScanCodeViewModel(
    private val scanner: CodeScanner,
    private val guest: PairingGuest,
) : ViewModel() {

    private val _state = MutableStateFlow<ScanCodeUiState>(ScanCodeUiState.Ready)
    val state: StateFlow<ScanCodeUiState> = _state.asStateFlow()

    private var attempt: Job? = null

    fun onPermissionDenied() {
        _state.value = ScanCodeUiState.PermissionNeeded
    }

    fun onScan() {
        // A second quick press must not open a second scanner.
        if (attempt?.isActive == true) return
        attempt = viewModelScope.launch {
            _state.value = ScanCodeUiState.Scanning
            _state.value = when (val result = scanner.scan()) {
                ScanResult.Closed -> ScanCodeUiState.Ready
                ScanResult.CameraDenied -> ScanCodeUiState.CameraDenied
                ScanResult.Unavailable -> ScanCodeUiState.ScannerUnavailable
                is ScanResult.Found -> pair(result.text)
            }
        }
    }

    private suspend fun pair(text: String): ScanCodeUiState {
        val invitation = PairingInvitation.fromQrText(text) ?: return ScanCodeUiState.OtherCode
        _state.value = ScanCodeUiState.Pairing
        return when (val outcome = guest.pair(invitation)) {
            is PairingOutcome.Paired -> ScanCodeUiState.Paired(outcome.device.name)
            PairingOutcome.Declined -> ScanCodeUiState.Declined
            PairingOutcome.CodeNotValid -> ScanCodeUiState.CodeNotValid
            PairingOutcome.Failed -> ScanCodeUiState.Failed
            is PairingOutcome.NotConnected -> when (outcome.problem) {
                is ConnectOutcome.UntrustedPeer -> ScanCodeUiState.WrongDevice
                ConnectOutcome.Unreachable -> ScanCodeUiState.Unreachable
                ConnectOutcome.NotAcceptedByPeer, ConnectOutcome.Failed -> ScanCodeUiState.Failed
            }
        }
    }
}
