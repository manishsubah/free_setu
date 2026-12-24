package com.manishsubah.freesetu.feature.devices

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModelTest {

    private val laptop = PairedDevice(KeyFingerprint("a".repeat(64)), "Office Mac", DeviceKind.Laptop)
    private val phone = PairedDevice(KeyFingerprint("b".repeat(64)), "Pixel 10", DeviceKind.Phone)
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

    @Test
    fun removesADeviceOnlyAfterTheUserConfirms() {
        val viewModel = viewModelWith(laptop, phone)
        viewModel.onRemove(phone)
        assertEquals(DevicesUiState.Paired(listOf(laptop, phone), toRemove = phone), viewModel.state.value)

        viewModel.onKeep()
        viewModel.onConfirmRemove()
        assertEquals(DevicesUiState.Paired(listOf(laptop, phone)), viewModel.state.value)
        assertEquals(emptyList(), pairedDevices.removed)

        viewModel.onRemove(phone)
        viewModel.onConfirmRemove()
        viewModel.onConfirmRemove()
        assertEquals(DevicesUiState.Paired(listOf(laptop, phone)), viewModel.state.value)
        assertEquals(listOf(phone.key), pairedDevices.removed)
    }

    @Test
    fun theQuestionStaysWhileItsDeviceIsInTheList() {
        val viewModel = viewModelWith(phone)
        viewModel.onRemove(phone)
        pairedDevices.current.trySend(listOf(laptop, phone))
        assertEquals(DevicesUiState.Paired(listOf(laptop, phone), toRemove = phone), viewModel.state.value)

        pairedDevices.current.trySend(listOf(laptop))
        assertEquals(DevicesUiState.Paired(listOf(laptop)), viewModel.state.value)
    }

    @Test
    fun showsWhenADeviceCouldNotBeRemoved() {
        pairedDevices.canRemove = false
        val viewModel = viewModelWith(phone)
        viewModel.onRemove(phone)
        viewModel.onConfirmRemove()
        assertEquals(DevicesUiState.Paired(listOf(phone), hasRemoveFailed = true), viewModel.state.value)

        viewModel.onRemove(phone)
        assertEquals(DevicesUiState.Paired(listOf(phone), toRemove = phone), viewModel.state.value)
    }

    private fun viewModelWith(vararg devices: PairedDevice) =
        DevicesViewModel(pairedDevices).also { pairedDevices.current.trySend(devices.toList()) }

    private class FakePairedDevices : PairedDevices {
        val removed = mutableListOf<KeyFingerprint>()
        var canRemove = true
        var current = Channel<List<PairedDevice>>(Channel.UNLIMITED)

        override fun all(): Flow<List<PairedDevice>> {
            current = Channel(Channel.UNLIMITED)
            return current.receiveAsFlow()
        }

        override suspend fun save(device: PairedDevice) = error("This screen never adds a device")

        override suspend fun remove(key: KeyFingerprint): Boolean {
            if (canRemove) removed += key
            return canRemove
        }
    }
}
