package com.manishsubah.freesetu.feature.pairing.match

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MatchingCode
import com.manishsubah.freesetu.core.domain.MatchingGuest
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class EnterAddressViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val request = PairingRequest(
        name = assertNotNull(DeviceName.from("Office Mac")),
        kind = DeviceKind.Laptop,
        key = KeyFingerprint("a".repeat(64)),
    )
    private val question = MatchingQuestion(request, MatchingCode("482913"))
    private val laptop = PairedDevice(request.key, "Office Mac", DeviceKind.Laptop, PeerAddress("192.168.1.5", 48620))

    private val guest = FakeGuest()
    private val viewModel = EnterAddressViewModel(guest)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun pairsAfterTheUserComparesTheCodes() = runTest(dispatcher) {
        connect("192.168.1.5")
        assertEquals(EnterAddressStep.Connecting, step())
        assertEquals(listOf(PeerAddress("192.168.1.5", 48621)), guest.addresses)

        val answer = compare()
        assertEquals(EnterAddressStep.Comparing(question), step())
        viewModel.onAnswer(true)
        assertTrue(answer.await())
        assertEquals(EnterAddressStep.WaitingForAnswer, step())

        guest.outcome.complete(PairingOutcome.Paired(laptop))
        assertEquals(EnterAddressStep.Paired("Office Mac"), step())
    }

    @Test
    fun tellsTheGuestWhenTheCodesAreDifferent() = runTest(dispatcher) {
        connect("192.168.1.5")
        val answer = compare()
        viewModel.onAnswer(false)
        assertFalse(answer.await())
        guest.outcome.complete(PairingOutcome.Declined)
        assertEquals(EnterAddressStep.Declined, step())
    }

    /** The laptop said no first, so the question is already gone. */
    @Test
    fun anAnswerThatComesTooLateChangesNothing() = runTest(dispatcher) {
        connect("192.168.1.5")
        compare().cancelAndJoin()
        guest.outcome.complete(PairingOutcome.Declined)
        viewModel.onAnswer(true)
        assertEquals(EnterAddressStep.Declined, step())
    }

    @Test
    fun aWrongAddressConnectsToNobody() {
        connect("laptop.example.com")
        assertEquals(EnterAddressStep.InvalidAddress, step())
        assertEquals(emptyList(), guest.addresses)

        viewModel.onAddressChange("192.168.1.5")
        assertEquals(EnterAddressUiState("192.168.1.5", EnterAddressStep.Ready), viewModel.state.value)
    }

    @Test
    fun aSecondQuickPressConnectsOnce() {
        connect("192.168.1.5:50000")
        viewModel.onConnect()
        assertEquals(listOf(PeerAddress("192.168.1.5", 50000)), guest.addresses)
    }

    @Test
    fun showsEachProblemAndKeepsTheAddress() {
        mapOf(
            PairingOutcome.Declined to EnterAddressStep.Declined,
            PairingOutcome.Failed to EnterAddressStep.Failed,
            PairingOutcome.CodeNotValid to EnterAddressStep.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.Unreachable) to EnterAddressStep.Unreachable,
            PairingOutcome.NotConnected(ConnectOutcome.UntrustedPeer(request.key)) to EnterAddressStep.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.NotAcceptedByPeer) to EnterAddressStep.Failed,
            PairingOutcome.NotConnected(ConnectOutcome.Failed) to EnterAddressStep.Failed,
        ).forEach { (outcome, problem) ->
            guest.outcome = CompletableDeferred(outcome)
            connect("192.168.1.5")
            assertEquals(EnterAddressUiState("192.168.1.5", problem), viewModel.state.value)
        }
        viewModel.onPermissionDenied()
        assertEquals(EnterAddressStep.PermissionNeeded, step())
    }

    private fun connect(address: String) {
        viewModel.onAddressChange(address)
        viewModel.onConnect()
    }

    private fun step() = viewModel.state.value.step

    private fun CoroutineScope.compare() = async { guest.isSameCode(question) }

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
