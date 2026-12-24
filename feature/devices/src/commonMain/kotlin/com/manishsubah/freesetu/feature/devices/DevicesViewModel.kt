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

sealed interface DevicesUiState {
    data object Loading : DevicesUiState
    data object Empty : DevicesUiState
    data object Failed : DevicesUiState
    data class Paired(val devices: List<PairedDevice>) : DevicesUiState
}

class DevicesViewModel(private val pairedDevices: PairedDevices) : ViewModel() {

    private val _state = MutableStateFlow<DevicesUiState>(DevicesUiState.Loading)
    val state: StateFlow<DevicesUiState> = _state.asStateFlow()

    private var watching: Job? = null

    init {
        watch()
    }

    fun onRetry() = watch()

    private fun watch() {
        watching?.cancel()
        _state.value = DevicesUiState.Loading
        watching = pairedDevices.all()
            .onEach { _state.value = if (it.isEmpty()) DevicesUiState.Empty else DevicesUiState.Paired(it) }
            .catch { _state.value = DevicesUiState.Failed }
            .launchIn(viewModelScope)
    }
}
