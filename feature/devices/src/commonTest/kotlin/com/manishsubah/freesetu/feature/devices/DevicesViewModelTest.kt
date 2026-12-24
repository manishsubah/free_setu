package com.manishsubah.freesetu.feature.devices

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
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

    private val laptop = PairedDevice(KeyFingerprint("a".repeat(64)), "Office Mac", DeviceKind.Laptop)
    private val pairedDevices = FakePairedDevices()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun showsDevicesAsTheyAreAddedAndRemoved() {
        val viewModel = DevicesViewModel(pairedDevices)
        assertEquals(DevicesUiState.Loading, viewModel.state.value)

        pairedDevices.current.trySend(listOf(laptop))
        assertEquals(DevicesUiState.Paired(listOf(laptop)), viewModel.state.value)

        pairedDevices.current.trySend(emptyList())
        assertEquals(DevicesUiState.Empty, viewModel.state.value)
    }

    @Test
    fun readsTheListAgainAfterAFailure() {
        val viewModel = DevicesViewModel(pairedDevices)
        pairedDevices.current.close(IllegalStateException("Damaged"))
        assertEquals(DevicesUiState.Failed, viewModel.state.value)

        viewModel.onRetry()
        assertEquals(DevicesUiState.Loading, viewModel.state.value)

        pairedDevices.current.trySend(listOf(laptop))
        assertEquals(DevicesUiState.Paired(listOf(laptop)), viewModel.state.value)
    }

    private class FakePairedDevices : PairedDevices {
        var current = Channel<List<PairedDevice>>(Channel.UNLIMITED)

        override fun all(): Flow<List<PairedDevice>> {
            current = Channel(Channel.UNLIMITED)
            return current.receiveAsFlow()
        }

        override suspend fun save(device: PairedDevice) = error("This screen only shows devices")
    }
}
