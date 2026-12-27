package com.manishsubah.freesetu.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.Nearby
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface DevicesUiState {
    data object Loading : DevicesUiState
    data object Empty : DevicesUiState
    data object Failed : DevicesUiState

    /** [toRemove] is the device the user is asked about. */
    data class Paired(
        val devices: List<PairedDevice>,
        val search: Search = Search.Allowed(),
        val toRemove: PairedDevice? = null,
        val hasRemoveFailed: Boolean = false,
    ) : DevicesUiState {
        /** Everywhere the [device] may be. The saved address comes last, because it may be old. */
        fun addressesOf(device: PairedDevice): List<PeerAddress> =
            (nearbyAddressesOf(device) + listOfNotNull(device.address)).distinct()

        fun isNearby(device: PairedDevice) = nearbyAddressesOf(device).isNotEmpty()

        private fun nearbyAddressesOf(device: PairedDevice) =
            (search as? Search.Allowed)?.addresses?.get(device.key).orEmpty()
    }
}

/** The search for paired devices on this network. */
sealed interface Search {
    data object Failed : Search
    data class Allowed(val addresses: Map<KeyFingerprint, List<PeerAddress>> = emptyMap()) : Search

    /** [isRefused] is true after the user has answered no. */
    data class NotAllowed(val isRefused: Boolean = false) : Search
}

/** Turning the phone closes the screen for a moment, and that should not start a new search. */
private val SEARCH_AFTER_CLOSING = 5.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModel(private val pairedDevices: PairedDevices, private val discovery: DeviceDiscovery) : ViewModel() {

    private val list = MutableStateFlow<DevicesUiState>(DevicesUiState.Loading)
    private val searchNumber = MutableStateFlow(0)
    private val isSearchRefused = MutableStateFlow(false)

    /** The search runs only while a screen reads this, because it keeps the Wi-Fi of the phone awake. */
    val state: StateFlow<DevicesUiState> = combine(list, search(), isSearchRefused) { shown, nearby, isRefused ->
        if (shown !is DevicesUiState.Paired) return@combine shown
        val search = when (nearby) {
            null -> Search.Failed
            is Nearby.Found -> Search.Allowed(nearby.addresses)
            Nearby.NotAllowed -> Search.NotAllowed(isRefused)
        }
        shown.copy(search = search)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(SEARCH_AFTER_CLOSING), DevicesUiState.Loading)

    private var watching: Job? = null

    init {
        watch()
    }

    fun onRetry() = watch()

    fun retrySearch() = searchNumber.update { it + 1 }

    fun onLocalNetworkAnswer(isAllowed: Boolean) {
        isSearchRefused.value = !isAllowed
        if (isAllowed) retrySearch()
    }

    fun onRemove(device: PairedDevice) = updatePaired { it.copy(toRemove = device, hasRemoveFailed = false) }

    fun onKeep() = updatePaired { it.copy(toRemove = null) }

    fun onConfirmRemove() {
        val device = (list.value as? DevicesUiState.Paired)?.toRemove ?: return
        updatePaired { it.copy(toRemove = null) }
        viewModelScope.launch {
            // On success the list itself changes.
            if (!pairedDevices.remove(device.key)) updatePaired { it.copy(hasRemoveFailed = true) }
        }
    }

    private fun search(): Flow<Nearby?> {
        val keys = list.map { shown -> (shown as? DevicesUiState.Paired)?.devices.orEmpty().map { it.key }.toSet() }
        return combine(keys.distinctUntilChanged(), searchNumber) { wanted, _ -> wanted }.flatMapLatest { wanted ->
            flow<Nearby?> {
                emit(Nearby.Found(emptyMap()))
                if (wanted.isNotEmpty()) emitAll(discovery.nearby(wanted))
            }.catch { failure ->
                if (failure is CancellationException) throw failure
                emit(null)
            }
        }
    }

    private fun watch() {
        watching?.cancel()
        list.value = DevicesUiState.Loading
        watching = flow { emitAll(pairedDevices.all()) }
            .onEach(::showDevices)
            .catch { list.value = DevicesUiState.Failed }
            .launchIn(viewModelScope)
    }

    private fun showDevices(devices: List<PairedDevice>) = list.update { current ->
        when {
            devices.isEmpty() -> DevicesUiState.Empty
            // Keeps the question on screen, unless its device is gone.
            current is DevicesUiState.Paired ->
                current.copy(devices = devices, toRemove = devices.find { it.key == current.toRemove?.key })
            else -> DevicesUiState.Paired(devices)
        }
    }

    private fun updatePaired(change: (DevicesUiState.Paired) -> DevicesUiState.Paired) =
        list.update { if (it is DevicesUiState.Paired) change(it) else it }
}
