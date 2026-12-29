package com.manishsubah.freesetu.feature.pairing.match

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MatchingCode
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairingDiscovery
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.WaitingDevice
import com.manishsubah.freesetu.core.domain.WaitingDevices
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ChooseDeviceViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val request = PairingRequest(
        name = assertNotNull(DeviceName.from("Office Mac")),
        kind = DeviceKind.Laptop,
        key = KeyFingerprint("a".repeat(64)),
    )
    private val question = MatchingQuestion(request, MatchingCode("482913"))
    private val laptop = PairedDevice(request.key, "Office Mac", DeviceKind.Laptop, PeerAddress("192.168.1.5", 48620))

    private val guest = FakeGuest()
    private val discovery = FakeDiscovery()
    private val viewModel by lazy { ChooseDeviceViewModel(guest, discovery) }
    private val office = WaitingDevice(request.name, PeerAddress("192.168.1.5", 50000))

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun searchFailureDoesNotBlockManualEntryOrStartAPairingAttempt() = viewModelTest {
        viewModel.onTypeInstead()
        viewModel.onAddressChange("192.168.1.5")
        discovery.fail = true
        discovery.found.value = WaitingDevices.Found(listOf(office))
        assertNull(viewModel.state.value.search)
        discovery.fail = false
        viewModel.retrySearch()
        assertEquals(WaitingDevices.Found(listOf(office)), viewModel.state.value.search)
        assertEquals("192.168.1.5", viewModel.state.value.typedAddress)
        assertTrue(guest.addresses.isEmpty())
        assertEquals(1, discovery.searches.value)
    }

    @Test
    fun showsLaptopsWhileTheyWait() = viewModelTest {
        assertEquals(WaitingDevices.Found(emptyList()), viewModel.state.value.search)
        discovery.found.value = WaitingDevices.Found(listOf(office))
        assertEquals(WaitingDevices.Found(listOf(office)), viewModel.state.value.search)
        discovery.found.value = WaitingDevices.Found(emptyList())
        assertEquals(WaitingDevices.Found(emptyList()), viewModel.state.value.search)
    }

    @Test
    fun showsThatTheSearchIsNotAllowedYet() = viewModelTest {
        discovery.found.value = WaitingDevices.NotAllowed
        assertEquals(WaitingDevices.NotAllowed, viewModel.state.value.search)
    }

    /** Searching keeps the Wi-Fi of the phone awake. */
    @Test
    fun searchesOnlyWhileTheScreenIsOpen() = runTest(dispatcher) {
        assertEquals(0, discovery.searches.value)
        val screen = launch { viewModel.state.collect {} }
        assertEquals(1, discovery.searches.value)
        screen.cancelAndJoin()
        advanceTimeBy(6.seconds)
        assertEquals(0, discovery.searches.value)
    }

    @Test
    fun pairsWithTheChosenLaptop() = viewModelTest {
        viewModel.onChoose(office)
        assertEquals(listOf(office.address), guest.addresses)
        val answer = compare()
        assertEquals(ChooseDeviceStep.Comparing(question), step())
        viewModel.onAnswer(true)
        assertTrue(answer.await())
        guest.outcome.complete(PairingOutcome.Paired(laptop))
        assertEquals(ChooseDeviceStep.Paired("Office Mac"), step())
    }

    @Test
    fun aSecondQuickTapConnectsOnce() = viewModelTest {
        viewModel.onChoose(office)
        viewModel.onChoose(office.copy(address = PeerAddress("192.168.1.9", 48621)))
        assertEquals(listOf(office.address), guest.addresses)
    }

    /** A laptop that comes or goes must not disturb the pairing that is running. */
    @Test
    fun theListDoesNotChangeTheStep() = viewModelTest {
        viewModel.onChoose(office)
        discovery.found.value = WaitingDevices.Found(emptyList())
        assertEquals(ChooseDeviceStep.Connecting, step())
    }

    @Test
    fun theAddressFieldOpensOnlyWhenAsked() = viewModelTest {
        assertNull(viewModel.state.value.typedAddress)
        viewModel.onTypeInstead()
        assertEquals("", viewModel.state.value.typedAddress)
    }

    @Test
    fun pairsAfterTheUserComparesTheCodes() = viewModelTest {
        connect("192.168.1.5")
        assertEquals(ChooseDeviceStep.Connecting, step())
        assertEquals(listOf(PeerAddress("192.168.1.5", 48621)), guest.addresses)

        val answer = compare()
        assertEquals(ChooseDeviceStep.Comparing(question), step())
        viewModel.onAnswer(true)
        assertTrue(answer.await())
        assertEquals(ChooseDeviceStep.WaitingForAnswer, step())

        guest.outcome.complete(PairingOutcome.Paired(laptop))
        assertEquals(ChooseDeviceStep.Paired("Office Mac"), step())
    }

    @Test
    fun tellsTheGuestWhenTheCodesAreDifferent() = viewModelTest {
        connect("192.168.1.5")
        val answer = compare()
        viewModel.onAnswer(false)
        assertFalse(answer.await())
        guest.outcome.complete(PairingOutcome.Declined)
        assertEquals(ChooseDeviceStep.Declined, step())
    }

    /** The laptop said no first, so the question is already gone. */
    @Test
    fun anAnswerThatComesTooLateChangesNothing() = viewModelTest {
        connect("192.168.1.5")
        compare().cancelAndJoin()
        guest.outcome.complete(PairingOutcome.Declined)
        viewModel.onAnswer(true)
        assertEquals(ChooseDeviceStep.Declined, step())
    }

    @Test
    fun aWrongAddressConnectsToNobody() = viewModelTest {
        connect("laptop.example.com")
        assertEquals(ChooseDeviceStep.InvalidAddress, step())
        assertEquals(emptyList(), guest.addresses)

        viewModel.onAddressChange("192.168.1.5")
        assertEquals(ChooseDeviceUiState(typedAddress = "192.168.1.5"), viewModel.state.value)
    }

    @Test
    fun anAddressOnTheInternetConnectsToNobody() = viewModelTest {
        listOf("8.8.8.8", "172.32.0.1", "192.169.0.1:48621").forEach {
            connect(it)
            assertEquals(ChooseDeviceStep.InvalidAddress, step(), it)
        }
        assertEquals(emptyList(), guest.addresses)
    }

    @Test
    fun aSecondQuickPressConnectsOnce() = viewModelTest {
        connect("192.168.1.5:50000")
        viewModel.onConnect()
        assertEquals(listOf(PeerAddress("192.168.1.5", 50000)), guest.addresses)
    }

    @Test
    fun showsEachProblemAndKeepsTheAddress() = viewModelTest {
        mapOf(
            PairingOutcome.Declined to ChooseDeviceStep.Declined,
            PairingOutcome.Failed to ChooseDeviceStep.Failed,
            PairingOutcome.CodeNotValid to ChooseDeviceStep.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.Unreachable) to ChooseDeviceStep.Unreachable,
            PairingOutcome.NotConnected(ConnectOutcome.UntrustedPeer(request.key)) to ChooseDeviceStep.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.NotAcceptedByPeer) to ChooseDeviceStep.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.Failed) to ChooseDeviceStep.Failed,
        ).forEach { (outcome, problem) ->
            guest.outcome = CompletableDeferred(outcome)
            connect("192.168.1.5")
            assertEquals(ChooseDeviceUiState(typedAddress = "192.168.1.5", step = problem), viewModel.state.value)
        }
        viewModel.onPermissionDenied()
        assertEquals(ChooseDeviceStep.PermissionNeeded, step())
    }

    /** Like the screen, this reads the state all the time. */
    private fun viewModelTest(test: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        backgroundScope.launch { viewModel.state.collect {} }
        test()
    }

    private fun connect(address: String) {
        viewModel.onAddressChange(address)
        viewModel.onConnect()
    }

    private fun step() = viewModel.state.value.step

    private fun CoroutineScope.compare() = async { guest.isSameCode(question) }

    private class FakeDiscovery : PairingDiscovery {
        val found = MutableStateFlow<WaitingDevices>(WaitingDevices.Found(emptyList()))
        val searches = found.subscriptionCount
        var fail = false
        override fun waitingDevices() = found.map { check(!fail); it }
    }

    private class FakeGuest : MatchingGuest {
        val addresses = mutableListOf<PeerAddress>()
        var isSameCode: suspend (MatchingQuestion) -> Boolean = { error("Not connected") }
        var outcome = CompletableDeferred<PairingOutcome>()

        override suspend fun pair(
            address: PeerAddress,
            isSameCode: suspend (MatchingQuestion) -> Boolean,
        ): PairingOutcome {
            addresses += address
            this.isSameCode = isSameCode
            return outcome.await()
        }
    }
}
