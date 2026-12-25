package com.manishsubah.freesetu.feature.transfer.receive

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.IncomingOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerListener
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.speed.TransferSpeed
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiveViewModelTest {

    private val phoneKey = KeyFingerprint("b".repeat(64))
    private val strangerKey = KeyFingerprint("c".repeat(64))
    private val scheduler = TestCoroutineScheduler()
    private val listener = FakeListener()
    private val pairedDevices = FakePairedDevices()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun trustsOnlyPairedPhones() {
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

    /** Otherwise a paired phone that connects at once would be refused. */
    @Test
    fun doesNotListenBeforeThePairedDevicesAreKnown() {
        ReceiveViewModel(listener, pairedDevices, scheduler.timeSource)
        assertFalse(listener.isListening)
        pairedDevices.send(setOf(phoneKey))
        assertTrue(listener.isListening)
    }

    @Test
    fun trustsNobodyWhenTheListCannotBeRead() {
        listeningViewModel(setOf(phoneKey))
        pairedDevices.fail()
        assertFalse(listener.isTrusted(phoneKey))
    }

    @Test
    fun aListThatNeverLoadsDoesNotStopReceiving() {
        ReceiveViewModel(listener, pairedDevices, scheduler.timeSource)
        pairedDevices.fail()
        assertTrue(listener.isListening)
        assertFalse(listener.isTrusted(phoneKey))
    }

    @Test
    fun showsWhenListeningFails() {
        val viewModel = ReceiveViewModel(listener, pairedDevices, scheduler.timeSource)
        pairedDevices.send()
        assertEquals(ReceiveUiState.Starting, viewModel.state.value)
        listener.fail()
        assertEquals(ReceiveUiState.Failed, viewModel.state.value)
    }

    @Test
    fun followsTheNetworkWithoutLosingAnythingElse() {
        val viewModel = listeningViewModel()
        listener.send(ListenerEvent.Finished(listOf(ReceivedFile("a.txt"))))
        val before = viewModel.listening()

        listener.send(ListenerEvent.NetworkChanged(isOnNetwork = false))
        assertEquals(before.copy(isOnNetwork = false), viewModel.listening())
        listener.send(ListenerEvent.NetworkChanged(isOnNetwork = true))
        assertEquals(before, viewModel.listening())
    }

    @Test
    fun acceptsFilesOnlyWhenTheUserSaysSo() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel(setOf(phoneKey))
        for (isAccepted in listOf(true, false)) {
            val offer = offer("a.txt")
            val answer = async { listener.shouldAccept(offer) }
            val question = assertNotNull(viewModel.listening().question)
            assertEquals(ReceiveQuestion("Phone", offer.files), question)
            assertFalse(answer.isCompleted)
            if (isAccepted) viewModel.onAccept(question) else viewModel.onDecline(question)
            assertEquals(isAccepted, answer.await())
            assertNull(viewModel.listening().question)
        }
    }

    @Test
    fun anAnswerIsNeverUsedForAnotherOffer() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel(setOf(phoneKey))
        val firstAnswer = async { listener.shouldAccept(offer("same.txt")) }
        val first = assertNotNull(viewModel.listening().question)
        firstAnswer.cancelAndJoin()
        assertNull(viewModel.listening().question)

        val secondAnswer = async { listener.shouldAccept(offer("same.txt")) }
        viewModel.onAccept(first)
        assertFalse(secondAnswer.isCompleted)
        secondAnswer.cancel()
    }

    /** The user can remove a device in the moment in which it sends. Then nobody knows its name. */
    @Test
    fun aDeviceWithoutANameIsDeclinedWithoutAsking() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel(setOf(phoneKey))
        val answer = async { listener.shouldAccept(offer("a.txt").copy(sender = strangerKey)) }
        assertNull(viewModel.listening().question)
        assertTrue(answer.isCompleted)
        assertFalse(answer.await())
    }

    @Test
    fun startsWhenTheUserAllowsIt() {
        val viewModel = ReceiveViewModel(listener, pairedDevices, scheduler.timeSource)
        pairedDevices.send()
        listener.send(ListenerEvent.NotAllowed)
        assertEquals(ReceiveUiState.NotAllowed, viewModel.state.value)
        listener.send(ListenerEvent.Ready(port = 48620))
        assertEquals(ReceiveUiState.Listening(48620), viewModel.state.value)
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

    /** Losing the Wi-Fi is exactly when nothing moves any more, so that event must not stop the measuring. */
    @Test
    fun showsTheSpeedAndNoticesWhenTheNetworkIsGone() {
        val viewModel = listeningViewModel()
        reportReceived(0)
        scheduler.advanceTimeBy(2.seconds)
        reportReceived(200)
        assertEquals(TransferSpeed(100, timeLeft = 8.seconds), viewModel.speed())

        listener.send(ListenerEvent.NetworkChanged(isOnNetwork = false))
        scheduler.advanceTimeBy(10.seconds)
        assertEquals(TransferSpeed(0, timeLeft = null), viewModel.speed())
        assertFalse(viewModel.listening().isOnNetwork)
    }

    @Test
    fun theNextTransferStartsMeasuringAgain() {
        val viewModel = listeningViewModel()
        reportReceived(0)
        scheduler.advanceTimeBy(2.seconds)
        reportReceived(200)
        val finished = listOf(ReceivedFile("a.txt"))
        listener.send(ListenerEvent.Finished(finished))
        scheduler.advanceTimeBy(10.seconds)
        assertEquals(ReceiveStatus.Finished(finished), viewModel.listening().transfer)

        reportReceived(0)
        assertNull(viewModel.speed())
    }

    @Test
    fun cancellingStopsTheTransferAndShowsWhatHappened() {
        val viewModel = listeningViewModel()
        reportReceived(100)
        viewModel.onCancel()
        assertEquals(1, listener.cancelled)

        val files = listOf(ReceivedFile("a.txt", ReceiveFailure.CancelledByReceiver))
        listener.send(ListenerEvent.Finished(files))
        assertEquals(ReceiveStatus.Finished(files), viewModel.listening().transfer)
    }

    private fun reportReceived(bytes: Long) =
        listener.send(ListenerEvent.Receiving(TransferProgress("a.txt", 1, 1, doneBytes = bytes, totalBytes = 1000)))

    private fun ReceiveViewModel.speed() = assertIs<ReceiveStatus.Receiving>(listening().transfer).speed

    private fun offer(name: String) = IncomingOffer(phoneKey, listOf(FileOffer(SafeFileName.from(name), size = 5)))

    private fun listeningViewModel(paired: Set<KeyFingerprint> = emptySet()) = ReceiveViewModel(listener, pairedDevices, scheduler.timeSource).also {
        pairedDevices.send(paired)
        listener.send(ListenerEvent.Ready(port = 48620))
    }

    private fun ReceiveViewModel.listening() = assertIs<ReceiveUiState.Listening>(state.value)

    private class FakeListener : PeerListener {
        private val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        private lateinit var trustedKeys: StateFlow<Set<KeyFingerprint>>
        val isListening get() = ::trustedKeys.isInitialized

        fun isTrusted(key: KeyFingerprint) = key in trustedKeys.value

        lateinit var shouldAccept: suspend (IncomingOffer) -> Boolean

        override fun listen(
            trustedKeys: StateFlow<Set<KeyFingerprint>>,
            shouldAccept: suspend (IncomingOffer) -> Boolean,
        ): Flow<ListenerEvent> {
            this.trustedKeys = trustedKeys
            this.shouldAccept = shouldAccept
            return events.receiveAsFlow()
        }

        var cancelled = 0
            private set

        override fun cancelReceiving() {
            cancelled++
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

        override suspend fun remove(key: KeyFingerprint) = error("Receiving files never removes a device")

        fun send(keys: Set<KeyFingerprint> = emptySet()) {
            lists.trySend(keys.map { PairedDevice(it, "Phone", DeviceKind.Phone) })
        }

        fun fail() {
            lists.close(IllegalStateException("Damaged"))
        }
    }
}
