package com.manishsubah.freesetu.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DevicesUiState {
    data object Loading : DevicesUiState
    data object Empty : DevicesUiState
    data object Failed : DevicesUiState

    /** [toRemove] is the device the user is asked about. */
    data class Paired(
        val devices: List<PairedDevice>,
        val toRemove: PairedDevice? = null,
        val hasRemoveFailed: Boolean = false,
    ) : DevicesUiState
}

class DevicesViewModel(private val pairedDevices: PairedDevices) : ViewModel() {

    private val _state = MutableStateFlow<DevicesUiState>(DevicesUiState.Loading)
    val state: StateFlow<DevicesUiState> = _state.asStateFlow()

    private var watching: Job? = null

    init {
        watch()
    }

    fun onRetry() = watch()

    fun onRemove(device: PairedDevice) = updatePaired { it.copy(toRemove = device, hasRemoveFailed = false) }

    fun onKeep() = updatePaired { it.copy(toRemove = null) }

    fun onConfirmRemove() {
        val device = (_state.value as? DevicesUiState.Paired)?.toRemove ?: return
        updatePaired { it.copy(toRemove = null) }
        viewModelScope.launch {
            // On success the list itself changes.
            if (!pairedDevices.remove(device.key)) updatePaired { it.copy(hasRemoveFailed = true) }
        }
    }

    private fun watch() {
        watching?.cancel()
        _state.value = DevicesUiState.Loading
        watching = pairedDevices.all()
            .onEach(::showDevices)
            .catch { _state.value = DevicesUiState.Failed }
            .launchIn(viewModelScope)
    }

    private fun showDevices(devices: List<PairedDevice>) = _state.update { current ->
        when {
            devices.isEmpty() -> DevicesUiState.Empty
            // Keeps the question on screen, unless its device is gone.
            current is DevicesUiState.Paired ->
                current.copy(devices = devices, toRemove = devices.find { it.key == current.toRemove?.key })
            else -> DevicesUiState.Paired(devices)
        }
    }

    private fun updatePaired(change: (DevicesUiState.Paired) -> DevicesUiState.Paired) =
        _state.update { if (it is DevicesUiState.Paired) change(it) else it }
}
