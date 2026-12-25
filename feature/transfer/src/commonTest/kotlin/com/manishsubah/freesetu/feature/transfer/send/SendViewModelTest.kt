package com.manishsubah.freesetu.feature.transfer.send

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.FileSender
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MAX_FILES_PER_TRANSFER
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairedDevices
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.domain.SentFile
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.feature.transfer.speed.TransferSpeed
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class SendViewModelTest {

    private val office = SendTarget("Office Mac", listOf(PeerAddress("192.168.1.5", 48620)), KeyFingerprint("a".repeat(64)))
    private val home = SendTarget("Home PC", listOf(PeerAddress("192.168.1.6", 48620)), KeyFingerprint("b".repeat(64)))
    private val unreachable = SendOutcome.NotConnected(ConnectOutcome.Unreachable)

    private val scheduler = TestCoroutineScheduler()
    private val sender = FakeSender()
    private val pairedDevices = FakePairedDevices()
    private val file = FileSource { error("The fake sender never opens the file") }
    private val viewModel by lazy { SendViewModel(sender, pairedDevices, scheduler.timeSource) }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun sendsTheChosenFilesToTheOpenedLaptop() {
        viewModel.onOpen(office)
        assertEquals(SendUiState(office, SendStep.Ready()), viewModel.state.value)

        val files = List(3) { file }
        viewModel.onFilesPicked(files)
        assertEquals(SendStep.OpeningFiles, step())
        assertEquals(listOf(Sent(office.addresses, office.key, files)), sender.sent)

        sender.report(SendEvent.WaitingForAnswer(listOf("a.txt")))
        assertEquals(SendStep.WaitingForAnswer(listOf("a.txt")), step())

        val progress = TransferProgress("a.txt", fileNumber = 1, fileCount = 1, doneBytes = 1, totalBytes = 2)
        sender.report(SendEvent.Sending(progress))
        assertEquals(SendStep.Sending(progress), step())

        val outcome = SendOutcome.Done(listOf(SentFile("a.txt")))
        sender.report(SendEvent.Finished(outcome))
        assertEquals(SendStep.Ready(outcome), step())
    }

    @Test
    fun showsTheSpeedAndNoticesWhenNothingMoves() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        reportSent(0)
        scheduler.advanceTimeBy(2.seconds)
        reportSent(200)
        assertEquals(TransferSpeed(100, timeLeft = 8.seconds), speed())

        // No more events arrive, as when the Wi-Fi is gone.
        scheduler.advanceTimeBy(10.seconds)
        assertEquals(TransferSpeed(0, timeLeft = null), speed())
    }

    @Test
    fun theNextTransferStartsMeasuringAgain() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        reportSent(0)
        scheduler.advanceTimeBy(2.seconds)
        reportSent(200)
        sender.report(SendEvent.Finished(unreachable))
        scheduler.advanceTimeBy(10.seconds)
        assertEquals(SendStep.Ready(unreachable), step())

        viewModel.onTryAgain()
        reportSent(0)
        assertNull(speed())
    }

    @Test
    fun aCancelledTransferStaysCancelled() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        reportSent(100)
        viewModel.onCancel()
        scheduler.advanceTimeBy(10.seconds)
        assertEquals(SendStep.Cancelled, step())
    }

    private fun reportSent(bytes: Long) =
        sender.report(SendEvent.Sending(TransferProgress("a.txt", 1, 1, doneBytes = bytes, totalBytes = 1000)))

    private fun speed() = assertIs<SendStep.Sending>(step()).speed

    @Test
    fun sendsNothingBeforeALaptopIsOpened() {
        viewModel.onFilesPicked(listOf(file))
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun aRunningTransferStaysOnScreenWhenAnotherLaptopIsOpened() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        viewModel.onOpen(home)
        assertEquals(SendUiState(office, SendStep.OpeningFiles), viewModel.state.value)
        assertEquals(0, sender.stopped)

        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(SentFile("a.txt")))))
        viewModel.onOpen(home)
        assertEquals(SendUiState(home, SendStep.Ready()), viewModel.state.value)
    }

    @Test
    fun theResultIsStillThereWhenTheSameLaptopIsOpenedAgain() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(SentFile("a.txt")))))
        viewModel.onOpen(office)
        assertEquals(SendStep.Ready(SendOutcome.Done(listOf(SentFile("a.txt")))), step())
    }

    @Test
    fun anOldProblemIsGoneWhenTheSameLaptopIsOpenedAgain() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        sender.report(SendEvent.Finished(unreachable))
        viewModel.onOpen(office)
        assertEquals(SendStep.Ready(), step())
    }

    @Test
    fun tryingAgainSendsTheSameFiles() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        sender.report(SendEvent.Finished(unreachable))
        assertEquals(SendStep.Ready(unreachable), step())

        viewModel.onTryAgain()
        val sent = Sent(office.addresses, office.key, listOf(file))
        assertEquals(listOf(sent, sent), sender.sent)
    }

    @Test
    fun filesChosenForOneLaptopAreNeverSentToAnother() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        sender.report(SendEvent.Finished(unreachable))
        viewModel.onOpen(home)
        viewModel.onTryAgain()
        assertEquals(listOf(office.key), sender.sent.map { it.key })
    }

    @Test
    fun cancellingStopsTheSender() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        viewModel.onCancel()
        assertEquals(1, sender.stopped)
        sender.report(SendEvent.WaitingForAnswer(listOf("late.txt")))
        assertEquals(SendStep.Cancelled, step())
    }

    @Test
    fun removingTheLaptopStopsItsTransfer() {
        pairedDevices.send(office, home)
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))

        pairedDevices.send(office)
        assertEquals(SendUiState(office, SendStep.OpeningFiles), viewModel.state.value)

        pairedDevices.send()
        assertEquals(1, sender.stopped)
        assertEquals(SendUiState(), viewModel.state.value)

        viewModel.onOpen(home)
        viewModel.onTryAgain()
        assertEquals(1, sender.sent.size)
    }

    /** A laptop that was paired a moment ago can be opened before this list has it. */
    @Test
    fun aLaptopThatIsNotInTheListYetIsNotTreatedAsRemoved() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        pairedDevices.send(home)
        pairedDevices.send()
        pairedDevices.fail()
        assertEquals(SendUiState(office, SendStep.OpeningFiles), viewModel.state.value)
        assertEquals(0, sender.stopped)
    }

    @Test
    fun tooManyFilesAreRefusedBeforeSending() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(List(MAX_FILES_PER_TRANSFER + 1) { file })
        assertEquals(SendStep.TooManyFiles, step())
        assertEquals(emptyList(), sender.sent)

        viewModel.onFilesPicked(List(MAX_FILES_PER_TRANSFER) { file })
        assertEquals(SendStep.OpeningFiles, step())
    }

    @Test
    fun filesThatFailedAreListedFirst() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(List(4) { file })
        val a = SentFile("a")
        val b = SentFile("b", SendProblem.NotSaved)
        val c = SentFile("c")
        val d = SentFile(null, SendProblem.Unreadable)
        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(a, b, c, d))))
        assertEquals(SendStep.Ready(SendOutcome.Done(listOf(b, d, a, c))), step())
    }

    private fun step() = viewModel.state.value.step

    private data class Sent(val addresses: List<PeerAddress>, val key: KeyFingerprint, val files: List<FileSource>)

    private class FakePairedDevices : PairedDevices {
        private val lists = Channel<List<PairedDevice>>(Channel.UNLIMITED)

        override fun all(): Flow<List<PairedDevice>> = lists.receiveAsFlow()

        override suspend fun save(device: PairedDevice) = error("Sending never pairs a device")

        override suspend fun remove(key: KeyFingerprint) = error("Sending never removes a device")

        fun send(vararg laptops: SendTarget) {
            lists.trySend(laptops.map { PairedDevice(it.key, it.name, DeviceKind.Laptop, it.addresses.first()) })
        }

        fun fail() {
            lists.close(IllegalStateException("Damaged"))
        }
    }

    private class FakeSender : FileSender {
        val sent = mutableListOf<Sent>()
        var stopped = 0
        private val events = Channel<SendEvent>(Channel.UNLIMITED)

        fun report(event: SendEvent) {
            events.trySend(event)
        }

        override fun send(addresses: List<PeerAddress>, trustedPeer: KeyFingerprint, files: List<FileSource>): Flow<SendEvent> {
            sent += Sent(addresses, trustedPeer, files)
            return events.receiveAsFlow()
                .transformWhile {
                    emit(it)
                    it !is SendEvent.Finished
                }
                .onCompletion { stopped++ }
        }
    }
}
