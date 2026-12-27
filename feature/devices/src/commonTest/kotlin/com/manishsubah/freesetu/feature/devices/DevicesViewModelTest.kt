package com.manishsubah.freesetu.feature.devices

import com.manishsubah.freesetu.core.domain.DeviceDiscovery
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.Nearby
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModelTest {

    private val laptop = PairedDevice(KeyFingerprint("a".repeat(64)), "Office Mac", DeviceKind.Laptop)
    private val phone = PairedDevice(KeyFingerprint("b".repeat(64)), "Pixel 10", DeviceKind.Phone)
    private val address = PeerAddress("192.168.1.5", 48620)
    private val pairedDevices = FakePairedDevices()
    private val discovery = FakeDiscovery()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun failedDiscoveryPreservesPairedDevicesAndCanRestart() {
        val model = viewModelWith(laptop)
        discovery.fail()
        assertEquals(Search.Failed, model.search())
        assertEquals(listOf(laptop), assertIs<DevicesUiState.Paired>(model.state.value).devices)
        model.retrySearch()
        assertEquals(Search.Allowed(), model.search())
        assertEquals(1, discovery.running)
    }

    @Test
    fun showsDevicesAsTheyAreAddedAndRemoved() {
        val viewModel = openScreen()
        assertEquals(DevicesUiState.Loading, viewModel.state.value)

        pairedDevices.current.trySend(listOf(laptop))
        assertEquals(DevicesUiState.Paired(listOf(laptop)), viewModel.state.value)

        pairedDevices.current.trySend(emptyList())
        assertEquals(DevicesUiState.Empty, viewModel.state.value)
    }

    @Test
    fun readsTheListAgainAfterAFailure() {
        val viewModel = openScreen()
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

    @Test
    fun showsWhereALaptopIsNow() {
        val viewModel = viewModelWith(laptop, phone)
        assertEquals(Search.Allowed(), viewModel.search())
        assertEquals(listOf(setOf(laptop.key, phone.key)), discovery.searches)

        val found = mapOf(laptop.key to listOf(address))
        discovery.report(Nearby.Found(found))
        assertEquals(Search.Allowed(found), viewModel.search())

        discovery.report(Nearby.Found(emptyMap()))
        assertEquals(Search.Allowed(), viewModel.search())
    }

    @Test
    fun searchesOnlyForDevicesInTheList() {
        val viewModel = openScreen()
        pairedDevices.current.trySend(emptyList())
        assertEquals(DevicesUiState.Empty, viewModel.state.value)
        assertEquals(0, discovery.searches.size)

        pairedDevices.current.trySend(listOf(laptop))
        pairedDevices.current.trySend(listOf(laptop.copy(name = "New name")))
        pairedDevices.current.trySend(listOf(phone))
        assertEquals(listOf(setOf(laptop.key), setOf(phone.key)), discovery.searches)
        assertEquals(1, discovery.running)
    }

    /** Searching keeps the Wi-Fi of the phone awake. */
    @Test
    fun searchesOnlyWhileTheScreenIsOpen() = runTest {
        val viewModel = DevicesViewModel(pairedDevices, discovery)
        pairedDevices.current.trySend(listOf(laptop))
        assertEquals(0, discovery.running)

        val looking = look(viewModel)
        assertEquals(1, discovery.running)

        // Turning the phone closes and opens the screen, which should not start a new search.
        looking.cancel()
        delay(1.seconds)
        val lookingAgain = look(viewModel)
        assertEquals(listOf(setOf(laptop.key)), discovery.searches)

        lookingAgain.cancel()
        delay(6.seconds)
        assertEquals(0, discovery.running)
    }

    @Test
    fun startsTheSearchAgainWhenTheUserAllowsIt() {
        val viewModel = viewModelWith(laptop)
        discovery.report(Nearby.NotAllowed)
        assertEquals(Search.NotAllowed(), viewModel.search())

        viewModel.onLocalNetworkAnswer(isAllowed = false)
        assertEquals(Search.NotAllowed(isRefused = true), viewModel.search())
        assertEquals(1, discovery.searches.size)

        viewModel.onLocalNetworkAnswer(isAllowed = true)
        assertEquals(Search.Allowed(), viewModel.search())
        assertEquals(2, discovery.searches.size)
        assertEquals(1, discovery.running)
    }

    /** The saved address comes last, because it may be old. It still helps on a network that blocks searching. */
    @Test
    fun knowsEveryAddressWorthTrying() {
        val saved = PeerAddress("192.168.1.9", 48620)
        val device = laptop.copy(address = saved)
        val found = DevicesUiState.Paired(listOf(device), Search.Allowed(mapOf(device.key to listOf(address, saved))))
        assertEquals(listOf(address, saved), found.addressesOf(device))
        assertEquals(listOf(saved), found.copy(search = Search.Allowed()).addressesOf(device))
        assertEquals(listOf(saved), found.copy(search = Search.NotAllowed()).addressesOf(device))
        assertEquals(emptyList(), found.copy(search = Search.Allowed()).addressesOf(laptop))
    }

    private fun viewModelWith(vararg devices: PairedDevice) =
        openScreen().also { pairedDevices.current.trySend(devices.toList()) }

    private fun openScreen() = DevicesViewModel(pairedDevices, discovery).also(::look)

    /** Reads the state like the screen does, until the returned job is cancelled. */
    private fun look(viewModel: DevicesViewModel) = viewModel.state.launchIn(CoroutineScope(Dispatchers.Main))

    private fun DevicesViewModel.search() = assertIs<DevicesUiState.Paired>(state.value).search

    private class FakeDiscovery : DeviceDiscovery {
        val searches = mutableListOf<Set<KeyFingerprint>>()
        var running = 0
        private var results = Channel<Nearby>(Channel.UNLIMITED)

        fun fail() = results.close(IllegalStateException("Search unavailable"))

        fun report(result: Nearby) {
            results.trySend(result)
        }

        override fun nearby(keys: Set<KeyFingerprint>): Flow<Nearby> {
            searches += keys
            running++
            results = Channel(Channel.UNLIMITED)
            return results.receiveAsFlow().onCompletion { running-- }
        }
    }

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
