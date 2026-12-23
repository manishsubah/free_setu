package com.manishsubah.freesetu.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.NearbyDevice
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

sealed interface DevicesUiState {
    data object Searching : DevicesUiState
    data object Empty : DevicesUiState
    data object Failed : DevicesUiState
    data class Found(val devices: List<NearbyDevice>) : DevicesUiState
}

class DevicesViewModel(private val discovery: DeviceDiscovery) : ViewModel() {

    private val _state = MutableStateFlow<DevicesUiState>(DevicesUiState.Searching)
    val state: StateFlow<DevicesUiState> = _state.asStateFlow()

    private var search: Job? = null

    init {
        search()
    }

    fun onRetry() = search()

    private fun search() {
        search?.cancel()
        _state.value = DevicesUiState.Searching
        search = discovery.nearbyDevices()
            .onEach { _state.value = if (it.isEmpty()) DevicesUiState.Empty else DevicesUiState.Found(it) }
            .catch { _state.value = DevicesUiState.Failed }
            .launchIn(viewModelScope)
    }
}
