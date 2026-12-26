package com.manishsubah.freesetu.feature.transfer.receive

import androidx.lifecycle.ViewModelStore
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
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiveViewModelTest {

    private val phoneKey = KeyFingerprint("b".repeat(64))
    private val strangerKey = KeyFingerprint("c".repeat(64))
    private val scheduler = TestCoroutineScheduler()
    private val listener = FakeListener()
    private val pairedDevices = FakePairedDevices()
    private val controller by lazy {
        ReceiveController(listener, pairedDevices, CoroutineScope(Dispatchers.Main), scheduler.timeSource)
    }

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
        newViewModel()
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
        newViewModel()
        pairedDevices.fail()
        assertTrue(listener.isListening)
        assertFalse(listener.isTrusted(phoneKey))
    }

    @Test
    fun showsWhenListeningFails() {
        val viewModel = newViewModel()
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
    fun resumeRestoresSenderNameWithoutAnOffer() = runTest(UnconfinedTestDispatcher()) {
        val model = listeningViewModel(setOf(phoneKey))
        listener.send(ListenerEvent.Receiving(TransferProgress("a", 1, 1, 1, 2), phoneKey))
        assertEquals("Phone", model.listening().senderName)
    }

    /** The notification shows it, also after the network has changed and the port with it. */
    @Test
    fun remembersWhoIsSending() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel(setOf(phoneKey))
        val answer = async { listener.shouldAccept(offer("a.txt")) }
        assertNull(viewModel.listening().senderName)
        viewModel.onAccept(assertNotNull(viewModel.listening().question))
        answer.await()
        assertEquals("Phone", viewModel.listening().senderName)
        listener.send(ListenerEvent.Ready(port = 2))
        assertEquals("Phone", viewModel.listening().senderName)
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
        val viewModel = newViewModel()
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

    /** On Android, the user can swipe the app away while files are moving. */
    @Test
    fun aTransferGoesOnWithoutTheScreenAndThenListeningStops() {
        val viewModel = listeningViewModel()
        reportReceived(100)
        viewModel.closeScreen()
        scheduler.advanceTimeBy(60.seconds)
        assertTrue(listener.isListening)

        val files = listOf(ReceivedFile("a.txt"))
        listener.send(ListenerEvent.Finished(files))
        // The last message to the sender may still be on its way.
        assertTrue(listener.isListening)
        scheduler.advanceTimeBy(10.seconds)
        assertFalse(listener.isListening)

        val reopened = newViewModel()
        pairedDevices.send()
        listener.send(ListenerEvent.Ready(port = 48620))
        assertTrue(listener.isListening)
        assertEquals(ReceiveStatus.Finished(files), reopened.listening().transfer)
    }

    /** The first data needs a moment to arrive after the user has accepted. */
    @Test
    fun aTransferCanStartJustAfterTheScreenIsGone() {
        listeningViewModel().closeScreen()
        scheduler.advanceTimeBy(1.seconds)
        reportReceived(0)
        scheduler.advanceTimeBy(60.seconds)
        assertTrue(listener.isListening)
    }

    @Test
    fun withoutAScreenNobodyIsAsked() = runTest(UnconfinedTestDispatcher()) {
        val viewModel = listeningViewModel(setOf(phoneKey))
        val open = async { listener.shouldAccept(offer("open.txt")) }
        reportReceived(0)
        viewModel.closeScreen()
        assertTrue(open.isCompleted)
        assertFalse(open.await())

        val late = async { listener.shouldAccept(offer("late.txt")) }
        assertTrue(late.isCompleted)
        assertFalse(late.await())
    }

    /** Android can open the new screen before it has closed the old one. */
    @Test
    fun closingTheOldScreenDoesNotStopTheNewOne() {
        val old = listeningViewModel()
        newViewModel()
        old.closeScreen()
        scheduler.advanceTimeBy(60.seconds)
        assertTrue(listener.isListening)
    }

    @Test
    fun openingTheScreenAgainSoonGoesOnListening() {
        listeningViewModel().closeScreen()
        scheduler.advanceTimeBy(1.seconds)
        newViewModel()
        scheduler.advanceTimeBy(60.seconds)
        assertTrue(listener.isListening)
        assertEquals(1, listener.starts)
    }

    /** Otherwise the port would still be taken, and this device would listen on another one. */
    @Test
    fun listensAgainOnlyWhenThePortIsFree() {
        listener.timeToClose = 2.seconds
        listeningViewModel().closeScreen()
        scheduler.advanceTimeBy(6.seconds)
        newViewModel()
        pairedDevices.send()
        assertEquals(1, listener.starts)
        scheduler.advanceTimeBy(2.seconds)
        assertEquals(2, listener.starts)
    }

    @Test
    fun openingTheScreenAgainTriesAgainAfterAFailure() {
        val viewModel = listeningViewModel()
        listener.fail()
        viewModel.closeScreen()
        assertEquals(ReceiveUiState.Failed, viewModel.state.value)
        assertEquals(ReceiveUiState.Starting, newViewModel().state.value)
        pairedDevices.send()
        assertEquals(2, listener.starts)
    }

    @Test
    fun waitingSurvivesScreenClosureAndANewProgressEventCancelsItsTimeout() {
        val model = listeningViewModel()
        val files = listOf(ReceivedFile("a", ReceiveFailure.Interrupted))
        listener.send(ListenerEvent.Finished(files, awaitingResume = true))
        assertEquals(ReceiveStatus.Waiting("a"), model.listening().transfer)
        model.closeScreen()
        scheduler.advanceTimeBy(10.seconds)
        assertTrue(listener.isListening)
        reportReceived(5)
        scheduler.advanceTimeBy(55.seconds)
        assertIs<ReceiveStatus.Receiving>(model.listening().transfer)
    }

    @Test
    fun waitingEndsWhenNoSenderReturns() {
        val model = listeningViewModel()
        val files = listOf(ReceivedFile("a", ReceiveFailure.Interrupted))
        listener.send(ListenerEvent.Finished(files, awaitingResume = true))
        scheduler.advanceTimeBy(61.seconds)
        assertEquals(ReceiveStatus.Finished(files), model.listening().transfer)
    }

    private fun reportReceived(bytes: Long) =
        listener.send(ListenerEvent.Receiving(TransferProgress("a.txt", 1, 1, doneBytes = bytes, totalBytes = 1000)))

    private fun ReceiveViewModel.speed() = assertIs<ReceiveStatus.Receiving>(listening().transfer).speed

    private fun offer(name: String) = IncomingOffer(phoneKey, listOf(FileOffer(SafeFileName.from(name), size = 5)))

    private fun newViewModel() = ReceiveViewModel(controller)

    private fun ReceiveViewModel.closeScreen() = ViewModelStore().also { it.put("receive", this) }.clear()

    private fun listeningViewModel(paired: Set<KeyFingerprint> = emptySet()) = newViewModel().also {
        pairedDevices.send(paired)
        listener.send(ListenerEvent.Ready(port = 48620))
    }

    private fun ReceiveViewModel.listening() = assertIs<ReceiveUiState.Listening>(state.value)

    private class FakeListener : PeerListener {
        private val events = Channel<ListenerEvent>(Channel.UNLIMITED)
        private lateinit var trustedKeys: StateFlow<Set<KeyFingerprint>>
        var isListening = false
            private set
        var timeToClose = Duration.ZERO
        var starts = 0
            private set

        fun isTrusted(key: KeyFingerprint) = key in trustedKeys.value

        lateinit var shouldAccept: suspend (IncomingOffer) -> Boolean

        override fun listen(
            trustedKeys: StateFlow<Set<KeyFingerprint>>,
            shouldAccept: suspend (IncomingOffer) -> Boolean,
        ): Flow<ListenerEvent> {
            starts++
            this.trustedKeys = trustedKeys
            this.shouldAccept = shouldAccept
            return events.receiveAsFlow().onStart { isListening = true }.onCompletion {
                withContext(NonCancellable) { delay(timeToClose) }
                isListening = false
            }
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
