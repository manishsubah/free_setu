package com.manishsubah.freesetu.feature.transfer.send

import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import com.manishsubah.freesetu.core.domain.TransferEntry
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.ResumableFileSender
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.FileOffer
import androidx.lifecycle.ViewModelStore
import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.DeviceKind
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
import kotlinx.coroutines.CoroutineScope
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
    private val file = Original("local")
    private val selected = FileOffer(SafeFileName.from("photo.jpg"), 3)
    private val viewModel by lazy { newViewModel() }

    private val controller by lazy {
        SendController(
            sender, pairedDevices, CoroutineScope(Dispatchers.Main), scheduler.timeSource,
            reviewDispatcher = UnconfinedTestDispatcher(scheduler),
        )
    }

    private fun newViewModel() = SendViewModel(controller)

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun pickedFilesDoNotTouchTheNetworkUntilConfirmed() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file, file))
        assertEquals(SendStep.Review(listOf(selected, selected), 6), step())
        assertEquals(emptyList(), sender.sent)
        viewModel.onTryAgain()
        assertEquals(listOf(Sent(office.addresses, office.key, listOf(file, file))), sender.sent)
    }

    @Test
    fun cancelledReviewCannotSendFiles() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        viewModel.onDiscardSelection()
        viewModel.onTryAgain()
        assertEquals(SendStep.Ready(), step())
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun unreadableSelectionCannotSendItsReadableSubset() {
        viewModel.onOpen(office)
        val unreadable = FileSource { error("Access ended") }
        viewModel.onFilesPicked(listOf(file, unreadable))
        viewModel.onTryAgain()
        assertEquals(SendStep.SelectionUnavailable, step())
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun switchingDevicesDiscardsThePreviousReview() {
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(file))
        viewModel.onOpen(home)
        viewModel.onTryAgain()
        assertEquals(SendUiState(home), viewModel.state.value)
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun reviewOnlyReadsMetadataAndClosesEachFile() {
        var closed = 0
        val metadataOnly = FileSource {
            object : OpenFile {
                override val name = "a.txt"
                override val size = 120L
                override fun read(buffer: ByteArray): Int = error("Review must not read contents")
                override fun close() { closed++ }
            }
        }
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(metadataOnly, metadataOnly))
        assertEquals(2, closed)
        assertEquals(240L, assertIs<SendStep.Review>(step()).totalBytes)
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun anOverflowingTotalDoesNotBecomeAnOffer() {
        val huge = FileSource {
            object : OpenFile {
                override val name = "huge.txt"
                override val size = Long.MAX_VALUE
                override fun read(buffer: ByteArray) = -1
                override fun close() = Unit
            }
        }
        viewModel.onOpen(office)
        viewModel.onFilesPicked(listOf(huge, file))
        assertEquals(SendStep.SelectionUnavailable, step())
        viewModel.onTryAgain()
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun sendsTheChosenFilesToTheOpenedLaptop() {
        viewModel.onOpen(office)
        assertEquals(SendUiState(office, SendStep.Ready()), viewModel.state.value)

        val files = List(3) { file }
        pickAndConfirm(files)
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
        pickAndConfirm(listOf(file))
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
        pickAndConfirm(listOf(file))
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
        pickAndConfirm(listOf(file))
        reportSent(100)
        viewModel.onCancel()
        scheduler.advanceTimeBy(10.seconds)
        assertEquals(SendStep.Cancelled, step())
    }

    /** On Android, the user can swipe the app away while files are moving. */
    @Test
    fun aTransferGoesOnWithoutTheScreenAndIsThereWhenItOpensAgain() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        ViewModelStore().apply { put("send", viewModel) }.clear()
        assertEquals(0, sender.stopped)

        reportSent(100)
        val reopened = newViewModel()
        assertEquals(office, reopened.state.value.target)
        assertEquals(100, assertIs<SendStep.Sending>(reopened.state.value.step).progress.doneBytes)

        reopened.onCancel()
        assertEquals(1, sender.stopped)
    }

    private fun reportSent(bytes: Long) =
        sender.report(SendEvent.Sending(TransferProgress("a.txt", 1, 1, doneBytes = bytes, totalBytes = 1000)))

    private fun speed() = assertIs<SendStep.Sending>(step()).speed

    @Test
    fun sendsNothingBeforeALaptopIsOpened() {
        pickAndConfirm(listOf(file))
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun aRunningTransferStaysOnScreenWhenAnotherLaptopIsOpened() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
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
        pickAndConfirm(listOf(file))
        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(SentFile("a.txt")))))
        viewModel.onOpen(office)
        assertEquals(SendStep.Ready(SendOutcome.Done(listOf(SentFile("a.txt")))), step())
    }

    @Test
    fun anOldProblemIsGoneWhenTheSameLaptopIsOpenedAgain() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        sender.report(SendEvent.Finished(unreachable))
        viewModel.onOpen(office)
        assertEquals(SendStep.Ready(), step())
    }

    @Test
    fun tryingAgainSendsTheSameFiles() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        sender.report(SendEvent.Finished(unreachable))
        assertEquals(SendStep.Ready(unreachable), step())

        viewModel.onTryAgain()
        val sent = Sent(office.addresses, office.key, listOf(file))
        assertEquals(listOf(sent, sent), sender.sent)
    }

    @Test
    fun filesChosenForOneLaptopAreNeverSentToAnother() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        sender.report(SendEvent.Finished(unreachable))
        viewModel.onOpen(home)
        viewModel.onTryAgain()
        assertEquals(listOf(office.key), sender.sent.map { it.key })
    }

    @Test
    fun cancellingStopsTheSender() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        viewModel.onCancel()
        assertEquals(1, sender.stopped)
        sender.report(SendEvent.WaitingForAnswer(listOf("late.txt")))
        assertEquals(SendStep.Cancelled, step())
    }

    /** Cancel can be pressed in the notification in the moment in which the transfer ends. */
    @Test
    fun cancellingTooLateKeepsTheResult() {
        viewModel.onOpen(office)
        viewModel.onCancel()
        assertEquals(SendStep.Ready(), step())

        pickAndConfirm(listOf(file))
        val outcome = SendOutcome.Done(listOf(SentFile("a.txt")))
        sender.report(SendEvent.Finished(outcome))
        viewModel.onCancel()
        assertEquals(SendStep.Ready(outcome), step())
    }

    @Test
    fun sharedFilesWaitUntilALaptopIsChosen() {
        val files = List(2) { file }
        controller.share(files)
        assertEquals(files, viewModel.state.value.sharedFiles)
        assertEquals(emptyList(), sender.sent)

        viewModel.onOpen(office)
        assertEquals(SendUiState(office, SendStep.Review(listOf(selected, selected), 6)), viewModel.state.value)
        viewModel.onTryAgain()
        assertEquals(listOf(Sent(office.addresses, office.key, files)), sender.sent)
    }

    @Test
    fun sharedFilesReplaceAnOldResult() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(SentFile("a.txt")))))
        controller.share(listOf(file, file))
        viewModel.onOpen(office)
        assertEquals(SendStep.Review(listOf(selected, selected), 6), step())
    }

    @Test
    fun sharedFilesKeepWaitingWhileAnotherTransferRuns() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        val shared = List(2) { file }
        controller.share(shared)
        viewModel.onOpen(home)
        assertEquals(SendUiState(office, SendStep.OpeningFiles, shared), viewModel.state.value)

        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(SentFile("a.txt")))))
        assertEquals(1, sender.sent.size)
        viewModel.onOpen(home)
        viewModel.onTryAgain()
        assertEquals(Sent(home.addresses, home.key, shared), sender.sent.last())
    }

    @Test
    fun sharedFilesAreForgottenOnRequestAndWithTheScreen() {
        controller.share(listOf(file))
        viewModel.onForgetShared()
        assertEquals(emptyList(), viewModel.state.value.sharedFiles)

        controller.share(listOf(file))
        ViewModelStore().apply { put("send", viewModel) }.clear()
        assertEquals(emptyList(), controller.state.value.sharedFiles)
    }

    @Test
    fun removingTheLaptopKeepsSharedFiles() {
        pairedDevices.send(office, home)
        viewModel.onOpen(office)
        controller.share(listOf(file))
        pairedDevices.send(home)
        assertEquals(SendUiState(sharedFiles = listOf(file)), viewModel.state.value)
    }

    @Test
    fun aRefusedPermissionKeepsSharedFilesButNotOldOnes() {
        viewModel.onOpen(office)
        viewModel.onPermissionDenied()
        assertEquals(SendStep.PermissionNeeded(hasFiles = false), step())

        controller.share(listOf(file))
        viewModel.onOpen(office)
        viewModel.onPermissionDenied()
        viewModel.onPermissionDenied()
        assertEquals(SendStep.PermissionNeeded(hasFiles = true), step())
        viewModel.onTryAgain()
        assertEquals(1, sender.sent.size)
    }

    @Test
    fun tooManySharedFilesAreRefusedToo() {
        controller.share(List(MAX_FILES_PER_TRANSFER + 1) { file })
        viewModel.onOpen(office)
        assertEquals(SendStep.TooManyFiles, step())
        viewModel.onTryAgain()
        assertEquals(emptyList(), sender.sent)
    }

    @Test
    fun removingTheLaptopStopsItsTransfer() {
        pairedDevices.send(office, home)
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))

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
        pickAndConfirm(listOf(file))
        pairedDevices.send(home)
        pairedDevices.send()
        pairedDevices.fail()
        assertEquals(SendUiState(office, SendStep.OpeningFiles), viewModel.state.value)
        assertEquals(0, sender.stopped)
    }

    @Test
    fun tooManyFilesAreRefusedBeforeSending() {
        viewModel.onOpen(office)
        pickAndConfirm(List(MAX_FILES_PER_TRANSFER + 1) { file })
        assertEquals(SendStep.TooManyFiles, step())
        assertEquals(emptyList(), sender.sent)

        pickAndConfirm(List(MAX_FILES_PER_TRANSFER) { file })
        assertEquals(SendStep.OpeningFiles, step())
    }

    @Test
    fun filesThatFailedAreListedFirst() {
        viewModel.onOpen(office)
        pickAndConfirm(List(4) { file })
        val a = SentFile("a")
        val b = SentFile("b", SendProblem.NotSaved)
        val c = SentFile("c")
        val d = SentFile(null, SendProblem.Unreadable)
        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(a, b, c, d))))
        assertEquals(SendStep.Ready(SendOutcome.Done(listOf(b, d, a, c))), step())
    }

    @Test
    fun reconnectKeepsProgressUntilBytesArriveOrTheUserCancels() {
        viewModel.onOpen(office)
        pickAndConfirm(listOf(file))
        val progress = TransferProgress("a", 1, 1, 25, 100)
        sender.report(SendEvent.Sending(progress))
        sender.report(SendEvent.Reconnecting(1, 5, false))
        assertEquals(SendStep.Reconnecting(1, 5, false, progress), step())
        sender.report(SendEvent.Reconnecting(2, 5, true))
        assertEquals(SendStep.Reconnecting(2, 5, true, progress), step())
        sender.report(SendEvent.Sending(progress.copy(doneBytes = 0)))
        assertEquals(SendStep.Sending(progress.copy(doneBytes = 0)), step())
        sender.report(SendEvent.Reconnecting(3, 5, false))
        viewModel.onCancel()
        assertEquals(SendStep.Cancelled, step())
        assertEquals(1, sender.stopped)
    }

    @Test
    fun restartShowsOnlyOutgoingBatchesAndResumesTheSelectedId() {
        val source = Original("local")
        val store = SavedBatches(office.key)
        val model = withCatalog(store, source)
        assertEquals(listOf("pending"), model.pending.value.map { it.id })
        assertEquals(listOf("photo.jpg"), model.pending.value.single().names)
        assertEquals(0, sender.sent.size)
        model.onOpen(home)
        model.onResume("pending")
        assertEquals(SendStep.ResumeUnavailable, model.state.value.step)
        assertEquals(0, sender.sent.size)
        model.onOpen(office)
        model.onResume("pending")
        assertEquals("pending", sender.resumed)
        assertEquals(listOf(Sent(office.addresses, office.key, listOf(source))), sender.sent)
        store.removed = true
        sender.report(SendEvent.Finished(SendOutcome.Done(listOf(SentFile("photo.jpg")))))
        assertEquals(emptyList(), model.pending.value)
    }

    @Test
    fun expiredAccessRequiresAnExactReselection() {
        val model = withCatalog(SavedBatches(office.key), null)
        model.onOpen(office)
        model.onResume("pending")
        assertEquals(SendStep.NeedsOriginals("pending"), model.state.value.step)
        model.onResume("pending", listOf(Original("different")))
        assertEquals(SendStep.NeedsOriginals("pending", true), model.state.value.step)
        assertEquals(0, sender.sent.size)
        model.onResume("pending", listOf(Original("local")))
        assertEquals("pending", sender.resumed)
    }

    @Test
    fun forgettingNeverRemovesAnIncomingRecordOrAnotherPeersSend() {
        val store = SavedBatches(office.key)
        val model = withCatalog(store, null)
        model.onOpen(home)
        model.onForget("pending")
        model.onOpen(office)
        model.onForget("incoming")
        assertEquals(false, store.removed)
        model.onForget("pending")
        assertEquals(true, store.removed)
        assertEquals(emptyList(), model.pending.value)
    }

    private fun withCatalog(store: SavedBatches, source: FileSource?): SendViewModel {
        val catalog = ResumeCatalog(store, SourceResolver { source }, UnconfinedTestDispatcher(scheduler))
        val model = SendViewModel(SendController(
            sender, pairedDevices, CoroutineScope(Dispatchers.Main), catalog = catalog,
            reviewDispatcher = UnconfinedTestDispatcher(scheduler),
        ))
        pairedDevices.send(office, home)
        return model
    }

    private class Original(private val ref: String) : FileSource {
        override fun reference() = ref
        override fun open() = object : OpenFile {
            override val name = "photo.jpg"
            override val size = 3L
            override fun read(buffer: ByteArray) = -1
            override fun close() = Unit
        }
    }

    private class SavedBatches(private val key: KeyFingerprint) : UnfinishedTransfers {
        var removed = false
        private val file = TransferEntry(FileOffer(SafeFileName.from("photo.jpg"), 3), source = "local")
        override suspend fun pending(peer: KeyFingerprint) = buildList {
            if (peer == key && !removed) add(UnfinishedTransfer("pending", key, false, 1, listOf(file)))
            add(UnfinishedTransfer("incoming", peer, true, 2, listOf(file)))
        }
        override suspend fun remove(id: String) {
            assertEquals("pending", id)
            removed = true
        }
        override suspend fun start(transfer: UnfinishedTransfer) = error("Unexpected start")
        override suspend fun opened(id: String, position: Int, partial: PartialFileId) = error("Unexpected file")
        override suspend fun completed(id: String, position: Int, savedName: String?) = error("Unexpected completion")
    }

    private fun pickAndConfirm(files: List<FileSource>) {
        viewModel.onFilesPicked(files)
        viewModel.onTryAgain()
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

    private class FakeSender : ResumableFileSender {
        var resumed: String? = null
        override fun resume(
            addresses: List<PeerAddress>, trustedPeer: KeyFingerprint, transferId: String, files: List<FileSource>,
        ): Flow<SendEvent> {
            resumed = transferId
            return send(addresses, trustedPeer, files)
        }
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
