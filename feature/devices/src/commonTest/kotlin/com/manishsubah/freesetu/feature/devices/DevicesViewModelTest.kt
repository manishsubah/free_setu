package com.manishsubah.freesetu.feature.devices

import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.NearbyDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModelTest {

    private val laptop = NearbyDevice("1", "Office Mac", DeviceKind.Laptop)
    private val discovery = FakeDiscovery()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun showsDevicesAsTheyAppearAndDisappear() {
        val viewModel = DevicesViewModel(discovery)
        assertEquals(DevicesUiState.Searching, viewModel.state.value)

        discovery.current.trySend(listOf(laptop))
        assertEquals(DevicesUiState.Found(listOf(laptop)), viewModel.state.value)

        discovery.current.trySend(emptyList())
        assertEquals(DevicesUiState.Empty, viewModel.state.value)
    }

    @Test
    fun searchesAgainAfterAFailure() {
        val viewModel = DevicesViewModel(discovery)
        discovery.current.close(IllegalStateException("No network"))
        assertEquals(DevicesUiState.Failed, viewModel.state.value)

        viewModel.onRetry()
        assertEquals(DevicesUiState.Searching, viewModel.state.value)

        discovery.current.trySend(listOf(laptop))
        assertEquals(DevicesUiState.Found(listOf(laptop)), viewModel.state.value)
    }

    private class FakeDiscovery : DeviceDiscovery {
        var current = Channel<List<NearbyDevice>>(Channel.UNLIMITED)

        override fun nearbyDevices(): Flow<List<NearbyDevice>> {
            current = Channel(Channel.UNLIMITED)
            return current.receiveAsFlow()
        }
    }
}
