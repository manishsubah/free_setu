package com.manishsubah.freesetu.feature.pairing.match

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MatchingCode
import com.manishsubah.freesetu.core.domain.MatchingEvent
import com.manishsubah.freesetu.core.domain.MatchingHost
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ShowAddressViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val addresses = listOf(PeerAddress("192.168.1.5", 48621))
    private val request = PairingRequest(
        name = assertNotNull(DeviceName.from("Pixel 10")),
        kind = DeviceKind.Phone,
        key = KeyFingerprint("c".repeat(64)),
    )
    private val question = MatchingQuestion(request, MatchingCode("482913"))
    private val phone = PairedDevice(request.key, request.name.value, request.kind)

    private val host = FakeHost()
    private val viewModel by lazy { ShowAddressViewModel(host, receivingPort = 48620) }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun pairsAfterTheUserComparesTheCodes() = runTest(dispatcher) {
        assertEquals(ShowAddressUiState.Preparing, state())
        assertEquals(listOf(48620), host.ports)
        host.send(MatchingEvent.Ready(assertNotNull(DeviceName.from("Office Mac")), addresses))
        assertEquals(ShowAddressUiState.WaitingForDevice("Office Mac", addresses), state())

        val answer = compare()
        assertEquals(ShowAddressUiState.Comparing(question), state())
        assertFalse(answer.isCompleted)

        viewModel.onAnswer(true)
        assertTrue(answer.await())
        assertEquals(ShowAddressUiState.WaitingForAnswer, state())

        host.end(PairingEvent.Paired(phone))
        assertEquals(ShowAddressUiState.Paired("Pixel 10"), state())
    }

    @Test
    fun tellsTheHostWhenTheCodesAreDifferent() = runTest(dispatcher) {
        viewModel
        val answer = compare()
        viewModel.onAnswer(false)
        assertFalse(answer.await())
        host.end(PairingEvent.Declined)
        assertEquals(ShowAddressUiState.Declined, state())
    }

    /** The phone said no first, so the question is already gone. */
    @Test
    fun anAnswerThatComesTooLateChangesNothing() = runTest(dispatcher) {
        viewModel
        compare().cancelAndJoin()
        host.end(PairingEvent.Declined)
        viewModel.onAnswer(true)
        assertEquals(ShowAddressUiState.Declined, state())
    }

    @Test
    fun anOldAnswerIsNotUsedForTheNextPhone() = runTest(dispatcher) {
        viewModel
        compare()
        viewModel.onAnswer(true)
        host.end(PairingEvent.Failed)
        viewModel.onTryAgain()
        val next = compare()
        assertFalse(next.isCompleted)
        assertEquals(ShowAddressUiState.Comparing(question), state())
        next.cancelAndJoin()
    }

    @Test
    fun showsEachProblemAndCanTryAgain() {
        mapOf(
            PairingEvent.Expired to ShowAddressUiState.Expired,
            PairingEvent.NoNetwork to ShowAddressUiState.NoNetwork,
            PairingEvent.Failed to ShowAddressUiState.Failed,
        ).forEach { (result, problem) ->
            viewModel.onTryAgain()
            assertEquals(ShowAddressUiState.Preparing, state())
            host.end(result)
            assertEquals(problem, state())
        }
    }

    @Test
    fun showsAProblemWhenTheHostCannotStart() {
        viewModel
        host.breakDown()
        assertEquals(ShowAddressUiState.Failed, state())
    }

    private fun state() = viewModel.state.value

    private fun CoroutineScope.compare() = async { host.isSameCode(question) }

    private class FakeHost : MatchingHost {
        val ports = mutableListOf<Int>()
        var isSameCode: suspend (MatchingQuestion) -> Boolean = { error("Nobody is waiting") }
        private var events = Channel<MatchingEvent>(Channel.UNLIMITED)

        fun send(event: MatchingEvent) {
            events.trySend(event)
        }

        fun end(result: PairingEvent.Ended) = send(MatchingEvent.Ended(result))

        fun breakDown() {
            events.close(IllegalStateException("No port is free"))
        }

        override fun waitForGuest(
            receivingPort: Int,
            isSameCode: suspend (MatchingQuestion) -> Boolean,
        ): Flow<MatchingEvent> {
            ports += receivingPort
            this.isSameCode = isSameCode
            events = Channel(Channel.UNLIMITED)
            return events.consumeAsFlow()
        }
    }
}
