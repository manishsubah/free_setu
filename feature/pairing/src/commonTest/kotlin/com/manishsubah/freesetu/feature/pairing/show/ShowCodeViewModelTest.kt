package com.manishsubah.freesetu.feature.pairing.show

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.DeviceName
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingHost
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PairingToken
import com.manishsubah.freesetu.core.domain.PeerAddress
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ShowCodeViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val invitation = PairingInvitation(
        addresses = listOf(PeerAddress("192.168.1.5", 50123)),
        key = KeyFingerprint("a".repeat(64)),
        token = PairingToken("b".repeat(32)),
    )
    private val request = PairingRequest(
        name = assertNotNull(DeviceName.from("Pixel 10")),
        kind = DeviceKind.Phone,
        key = KeyFingerprint("c".repeat(64)),
    )
    private val phone = PairedDevice(request.key, request.name.value, request.kind)

    private val host = FakeHost()
    private val viewModel by lazy { ShowCodeViewModel(host, receivingPort = 48620) }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun pairsAfterTheUserAgrees() = runTest(dispatcher) {
        assertEquals(ShowCodeUiState.Preparing, state())
        assertEquals(listOf(48620), host.ports)
        host.send(PairingEvent.Ready(invitation))
        assertEquals(ShowCodeUiState.ShowingCode(invitation), state())

        val answer = askAboutThePhone()
        assertEquals(ShowCodeUiState.Asking(request), state())
        assertFalse(answer.isCompleted)

        viewModel.onAnswer(true)
        assertTrue(answer.await())
        assertEquals(ShowCodeUiState.Saving, state())

        host.send(PairingEvent.Paired(phone))
        assertEquals(ShowCodeUiState.Paired("Pixel 10"), state())
    }

    @Test
    fun tellsTheHostWhenTheUserSaysNo() = runTest(dispatcher) {
        viewModel
        val answer = askAboutThePhone()
        viewModel.onAnswer(false)
        assertFalse(answer.await())
        host.send(PairingEvent.Declined)
        assertEquals(ShowCodeUiState.Declined, state())
    }

    @Test
    fun anAnswerThatComesTooLateChangesNothing() = runTest(dispatcher) {
        viewModel
        val answer = askAboutThePhone()
        answer.cancelAndJoin()
        host.send(PairingEvent.Declined)
        viewModel.onAnswer(true)
        assertEquals(ShowCodeUiState.Declined, state())
    }

    @Test
    fun anOldAnswerIsNotUsedForTheNextPhone() = runTest(dispatcher) {
        viewModel
        askAboutThePhone()
        viewModel.onAnswer(true)
        host.send(PairingEvent.Failed)
        viewModel.onNewCode()
        val next = askAboutThePhone()
        assertFalse(next.isCompleted)
        assertEquals(ShowCodeUiState.Asking(request), state())
        next.cancelAndJoin()
    }

    @Test
    fun showsEachProblemAndThenANewCode() {
        mapOf(
            PairingEvent.Expired to ShowCodeUiState.Expired,
            PairingEvent.NoNetwork to ShowCodeUiState.NoNetwork,
            PairingEvent.Failed to ShowCodeUiState.Failed,
        ).forEach { (event, problem) ->
            viewModel.onNewCode()
            assertEquals(ShowCodeUiState.Preparing, state())
            host.send(event)
            assertEquals(problem, state())
        }
        viewModel.onNewCode()
        host.send(PairingEvent.Ready(invitation))
        assertEquals(ShowCodeUiState.ShowingCode(invitation), state())
    }

    @Test
    fun showsAProblemWhenTheHostCannotStart() {
        viewModel
        host.breakDown()
        assertEquals(ShowCodeUiState.Failed, state())
    }

    private fun state() = viewModel.state.value

    private fun CoroutineScope.askAboutThePhone() = async { host.shouldPair(request) }

    private class FakeHost : PairingHost {
        val ports = mutableListOf<Int>()
        lateinit var shouldPair: suspend (PairingRequest) -> Boolean
        private var events = Channel<PairingEvent>(Channel.UNLIMITED)

        fun send(event: PairingEvent) {
            events.trySend(event)
        }

        fun breakDown() {
            events.close(IllegalStateException("No port is free"))
        }

        override fun invite(receivingPort: Int, shouldPair: suspend (PairingRequest) -> Boolean): Flow<PairingEvent> {
            ports += receivingPort
            this.shouldPair = shouldPair
            events = Channel(Channel.UNLIMITED)
            return events.consumeAsFlow()
        }
    }
}
