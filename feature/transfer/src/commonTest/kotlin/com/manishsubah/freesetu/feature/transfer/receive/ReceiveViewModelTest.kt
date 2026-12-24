package com.manishsubah.freesetu.feature.transfer.receive

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.TransferProgress
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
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

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiveViewModelTest {

    private val laptopKey = KeyFingerprint("a".repeat(64))
    private val phoneKey = KeyFingerprint("b".repeat(64))
    private val strangerKey = KeyFingerprint("c".repeat(64))
    private val listener = FakeListener()
    private val pairedDevices = FakePairedDevices()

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
    fun trustsPairedPhonesWithoutAsking() {
        listeningViewModel(setOf(phoneKey))
        assertTrue(listener.isTrusted(phoneKey))
        assertFalse(listener.isTrusted(strangerKey))
    }

    @Test
    fun changesInTheListCountAtOnce() {
        listeningViewModel()
        pairedDevices.send(setOf(phoneKey))
        assertTrue(listener.isTrusted(phoneKey))

        pairedDevices.send()
        assertFalse(listener.isTrusted(phoneKey))
    }

    /** Otherwise a paired phone that connects at once would be treated as a stranger. */
    @Test
    fun doesNotListenBeforeThePairedDevicesAreKnown() {
        ReceiveViewModel(listener, pairedDevices)
        assertFalse(listener.isListening)
        pairedDevices.send(setOf(phoneKey))
        assertTrue(listener.isListening)
    }

    /** Fails closed: nobody is trusted, but the user can still compare keys. */
    @Test
    fun trustsNobodyWhenTheListCannotBeRead() {
        val viewModel = listeningViewModel(setOf(phoneKey))
        pairedDevices.fail()
        assertFalse(listener.isTrusted(phoneKey))

        listener.send(ListenerEvent.Refused(phoneKey))
        viewModel.onAllow(phoneKey)
        assertTrue(listener.isTrusted(phoneKey))
    }

    @Test
    fun aListThatNeverLoadsDoesNotStopReceiving() {
        ReceiveViewModel(listener, pairedDevices)
        pairedDevices.fail()
        assertTrue(listener.isListening)
        assertFalse(listener.isTrusted(phoneKey))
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
        val viewModel = ReceiveViewModel(listener, pairedDevices)
        pairedDevices.send()
        assertEquals(ReceiveUiState.Starting, viewModel.state.value)
        listener.fail()
        assertEquals(ReceiveUiState.Failed, viewModel.state.value)
    }

    @Test
    fun acceptsFilesOnlyWhenTheUserSaysSo() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel()
        for (isAccepted in listOf(true, false)) {
            val offer = offer("a.txt")
            val answer = async { listener.shouldAccept(offer) }
            assertEquals(offer, viewModel.listening().offer)
            assertFalse(answer.isCompleted)
            if (isAccepted) viewModel.onAcceptFiles(offer) else viewModel.onDeclineFiles(offer)
            assertEquals(isAccepted, answer.await())
            assertNull(viewModel.listening().offer)
        }
    }

    @Test
    fun anAnswerIsNeverUsedForAnotherOffer() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel()
        val first = offer("same.txt")
        val firstAnswer = async { listener.shouldAccept(first) }
        firstAnswer.cancelAndJoin()
        assertNull(viewModel.listening().offer)

        val secondAnswer = async { listener.shouldAccept(offer("same.txt")) }
        viewModel.onAcceptFiles(first)
        assertFalse(secondAnswer.isCompleted)
        secondAnswer.cancel()
    }

    @Test
    fun showsHowTheTransferIsGoing() {
        val viewModel = listeningViewModel()
        val progress = TransferProgress("a.txt", fileNumber = 1, fileCount = 2, doneBytes = 1, totalBytes = 2)
        val saved = ReceivedFile("a.txt")
        val damaged = ReceivedFile("b.txt", ReceiveFailure.Damaged)
        mapOf(
            ListenerEvent.Receiving(progress) to ReceiveStatus.Receiving(progress),
            // Files that failed come first, so a long list cannot hide them.
            ListenerEvent.Finished(listOf(saved, damaged)) to ReceiveStatus.Finished(listOf(damaged, saved)),
        ).forEach { (event, status) ->
            listener.send(event)
            assertEquals(status, viewModel.listening().transfer)
        }
    }

    private fun offer(name: String) = listOf(FileOffer(SafeFileName.from(name), size = 5))

    private fun listeningViewModel(paired: Set<KeyFingerprint> = emptySet()) = ReceiveViewModel(listener, pairedDevices).also {
        pairedDevices.send(paired)
        listener.send(ListenerEvent.Ready(laptopKey, 48620, listOf(PeerAddress("192.168.1.5", 48620))))
    }

    private fun ReceiveViewModel.listening() = assertIs<ReceiveUiState.Listening>(state.value)

    private class FakeListener : PeerListener {
        private val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        lateinit var isTrusted: (KeyFingerprint) -> Boolean
        val isListening get() = ::isTrusted.isInitialized

        lateinit var shouldAccept: suspend (List<FileOffer>) -> Boolean

        override fun listen(
            isTrusted: (KeyFingerprint) -> Boolean,
            shouldAccept: suspend (List<FileOffer>) -> Boolean,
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

    private class FakePairedDevices : PairedDevices {
        private val lists = Channel<List<PairedDevice>>(Channel.UNLIMITED)

        override fun all(): Flow<List<PairedDevice>> = lists.receiveAsFlow()

        override suspend fun save(device: PairedDevice) = error("Receiving files never pairs a device")

        fun send(keys: Set<KeyFingerprint> = emptySet()) {
            lists.trySend(keys.map { PairedDevice(it, "Phone", DeviceKind.Phone) })
        }

        fun fail() {
            lists.close(IllegalStateException("Damaged"))
        }
    }
}
