package com.manishsubah.freesetu.receive

import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.TransferProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiveViewModelTest {

    private val laptopKey = KeyFingerprint("a".repeat(64))
    private val phoneKey = KeyFingerprint("b".repeat(64))
    private val strangerKey = KeyFingerprint("c".repeat(64))
    private val listener = FakeListener()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun trustsAPhoneOnlyAfterTheUserAllowsIt() {
        val viewModel = listeningViewModel()
        assertFalse(listener.isTrusted(phoneKey))

        listener.send(ListenerEvent.Refused(phoneKey))
        assertEquals(phoneKey, viewModel.listening().keyToCheck)
        assertFalse(listener.isTrusted(phoneKey))

        viewModel.onAllow(phoneKey)
        assertNull(viewModel.listening().keyToCheck)
        assertTrue(listener.isTrusted(phoneKey))
        assertFalse(listener.isTrusted(strangerKey))

        listener.send(ListenerEvent.Connected(phoneKey))
        assertTrue(viewModel.listening().isPhoneConnected)
    }

    @Test
    fun aStrangerCannotReplaceTheKeyOnScreen() {
        val viewModel = listeningViewModel()
        listener.send(ListenerEvent.Refused(phoneKey))
        listener.send(ListenerEvent.Refused(strangerKey))
        assertEquals(phoneKey, viewModel.listening().keyToCheck)
    }

    @Test
    fun aRefusedPhoneStaysUntrusted() {
        val viewModel = listeningViewModel()
        listener.send(ListenerEvent.Refused(phoneKey))
        viewModel.onRefuse()
        assertNull(viewModel.listening().keyToCheck)
        assertFalse(listener.isTrusted(phoneKey))
    }

    @Test
    fun showsWhenListeningFails() {
        val viewModel = ReceiveViewModel(listener)
        assertEquals(ReceiveUiState.Starting, viewModel.state.value)
        listener.fail()
        assertEquals(ReceiveUiState.Failed, viewModel.state.value)
    }

    @Test
    fun acceptsAFileOnlyWhenTheUserSaysSo() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel()
        for (isAccepted in listOf(true, false)) {
            val offer = offer("a.txt")
            val answer = async { listener.shouldAccept(offer) }
            assertEquals(offer, viewModel.listening().offer)
            assertFalse(answer.isCompleted)
            if (isAccepted) viewModel.onAcceptFile(offer) else viewModel.onDeclineFile(offer)
            assertEquals(isAccepted, answer.await())
            assertNull(viewModel.listening().offer)
        }
    }

    @Test
    fun anAnswerIsNeverUsedForAnotherFile() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel()
        val first = offer("same.txt")
        val firstAnswer = async { listener.shouldAccept(first) }
        firstAnswer.cancelAndJoin()
        assertNull(viewModel.listening().offer)

        val secondAnswer = async { listener.shouldAccept(offer("same.txt")) }
        viewModel.onAcceptFile(first)
        assertFalse(secondAnswer.isCompleted)
        secondAnswer.cancel()
    }

    @Test
    fun showsHowTheTransferIsGoing() {
        val viewModel = listeningViewModel()
        val progress = TransferProgress("a.txt", 1, 2)
        mapOf(
            ListenerEvent.Receiving(progress) to ReceiveStatus.Receiving(progress),
            ListenerEvent.Received("a.txt") to ReceiveStatus.Received("a.txt"),
            ListenerEvent.ReceiveFailed("a.txt", ReceiveFailure.Damaged) to
                ReceiveStatus.Failed("a.txt", ReceiveFailure.Damaged),
        ).forEach { (event, status) ->
            listener.send(event)
            assertEquals(status, viewModel.listening().transfer)
        }
    }

    private fun offer(name: String) = FileOffer(SafeFileName.from(name), size = 5)

    private fun listeningViewModel() = ReceiveViewModel(listener).also {
        listener.send(ListenerEvent.Ready(laptopKey, listOf(PeerAddress("192.168.1.5", 48620))))
    }

    private fun ReceiveViewModel.listening() = assertIs<ReceiveUiState.Listening>(state.value)

    private class FakeListener : PeerListener {
        private val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        lateinit var isTrusted: (KeyFingerprint) -> Boolean

        lateinit var shouldAccept: suspend (FileOffer) -> Boolean

        override fun listen(
            isTrusted: (KeyFingerprint) -> Boolean,
            shouldAccept: suspend (FileOffer) -> Boolean,
        ): Flow<ListenerEvent> {
            this.isTrusted = isTrusted
            this.shouldAccept = shouldAccept
            return events.receiveAsFlow()
        }

        fun send(event: ListenerEvent) {
            events.trySend(event)
        }

        fun fail() {
            events.close(IllegalStateException("Cannot listen"))
        }
    }
}
