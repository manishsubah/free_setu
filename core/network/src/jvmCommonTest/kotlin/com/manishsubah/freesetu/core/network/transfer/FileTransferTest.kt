package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.IncomingOffer
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.PartialFileId
import com.manishsubah.freesetu.core.domain.PartialFiles
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.ReceivedFile
import com.manishsubah.freesetu.core.domain.Refusal
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.domain.SendProblem
import com.manishsubah.freesetu.core.domain.SentFile
import com.manishsubah.freesetu.core.domain.TransferEntry
import com.manishsubah.freesetu.core.domain.TransferProgress
import com.manishsubah.freesetu.core.domain.UnfinishedTransfer
import com.manishsubah.freesetu.core.domain.UnfinishedTransfers
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsFixture
import com.manishsubah.freesetu.core.network.tls.TlsHandshaker
import com.manishsubah.freesetu.core.network.tls.TlsRole
import com.manishsubah.freesetu.core.network.tls.TlsServer
import com.manishsubah.freesetu.core.network.tls.freeLoopbackPort
import com.manishsubah.freesetu.core.network.tls.greetAsClient
import com.manishsubah.freesetu.core.network.tls.greetAsServer
import com.manishsubah.freesetu.core.protocol.Answer
import com.manishsubah.freesetu.core.protocol.Cancel
import com.manishsubah.freesetu.core.protocol.Complete
import com.manishsubah.freesetu.core.protocol.Decision
import com.manishsubah.freesetu.core.protocol.FileEnd
import com.manishsubah.freesetu.core.protocol.FileResult
import com.manishsubah.freesetu.core.protocol.FileStart
import com.manishsubah.freesetu.core.protocol.FileUnreadable
import com.manishsubah.freesetu.core.protocol.FrameHeader
import com.manishsubah.freesetu.core.protocol.MAX_UNCONFIRMED_FILES
import com.manishsubah.freesetu.core.protocol.MessageCodec
import com.manishsubah.freesetu.core.protocol.Offer
import com.manishsubah.freesetu.core.protocol.Side
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** The hash of an empty file. */
private const val EMPTY_SHA_256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

class FileTransferTest {

    private val tls = TlsFixture()
    private val sink = MemorySink()
    private val records = TestTransfers()

    private class TestTransfers : UnfinishedTransfers {
        var started = 0
        var batch: UnfinishedTransfer? = null
        var active: PartialFileId? = null
        override suspend fun start(transfer: UnfinishedTransfer): Boolean {
            started++
            batch = transfer
            return true
        }
        override suspend fun opened(id: String, position: Int, partial: PartialFileId): Boolean {
            active = partial
            return true
        }
        val confirmations = ConcurrentLinkedQueue<Pair<Int, String?>>()
        override suspend fun completed(id: String, position: Int, savedName: String?) {
            confirmations.add(position to savedName)
        }
        override suspend fun remove(id: String) {
            batch = null
        }
        override suspend fun pending(peer: KeyFingerprint) = listOfNotNull(batch).filter { it.peer == peer }
    }
    private val trustedKeys = MutableStateFlow(setOf(tls.phone.fingerprint))
    private val events = Channel<ListenerEvent>(Channel.UNLIMITED)
    private lateinit var receiver: FileReceiver
    private val offers = ConcurrentLinkedQueue<IncomingOffer>()

    private val batchId = "026e9a31-40cc-48b7-97c1-88f7727e9022"

    @Test
    fun resumeSkipsPublishedFilesAndAppendsAtAnUnalignedOffset() = transferTest {
        val files = offer("done" to 2, "a.txt" to 5).files.map { TransferEntry(it) }
        val outgoing = TestTransfers()
        outgoing.batch = UnfinishedTransfer(batchId, tls.laptop.fingerprint, false, 1, files)
        records.batch = UnfinishedTransfer(batchId, tls.phone.fingerprint, true, 1, listOf(
            files[0].copy(completed = true), files[1].copy(partial = PartialFileId("a.txt")),
        ))
        sink.retained = "hel".encodeToByteArray()
        withReceiver { address ->
            val events = tls.sender(transfers = outgoing).resume(
                listOf(address), tls.laptop.fingerprint, batchId,
                listOf(MemoryFile("done", ByteArray(2)), MemoryFile("a.txt", "hello".encodeToByteArray())),
            ).toList()
            assertEquals(SendEvent.Finished(sent("done", "a.txt")), events.last())
        }
        assertTrue(offers.isEmpty())
        assertEquals(listOf(0 to null, 1 to null), outgoing.confirmations.toList())
        assertEquals(listOf(1 to "a.txt"), records.confirmations.toList())
        assertEquals(setOf("a.txt"), sink.saved.keys)
        assertContentEquals("hello".encodeToByteArray(), sink.saved["a.txt"])
        assertEquals(null, records.batch)
        assertEquals(null, outgoing.batch)
    }

    @Test
    fun resumeRefusesAnUnknownIdChangedListWrongPeerOrWrongDirection() = transferTest {
        val request = offer("a" to 4, "b" to 3).copy(transferId = batchId, resume = true)
        val batch = UnfinishedTransfer(batchId, tls.phone.fingerprint, true, 1, request.files.map { TransferEntry(it) })
        withReceiver { address ->
            for (invalid in listOf(null, batch.copy(id = "other"), batch.copy(files = batch.files.reversed()),
                batch.copy(peer = tls.stranger.fingerprint), batch.copy(incoming = false))) {
                records.batch = invalid
                tls.connect(address).use {
                    val channel = TransferChannel(it, Side.Sender)
                    channel.send(request)
                    assertEquals(Answer(Decision.Declined), channel.receiveMessage())
                }
                assertEquals(invalid, records.batch)
            }
        }
        assertTrue(offers.isEmpty())
        assertEquals(0, sink.created)
    }

    @Test
    fun lowSpaceOnResumeReportsTheFailureAndKeepsTheAcceptedPartial() = transferTest {
        val request = offer("published" to 2, "a.txt" to 5).copy(transferId = batchId, resume = true)
        val files = request.files.map { TransferEntry(it) }
        val batch = UnfinishedTransfer(batchId, tls.phone.fingerprint, true, 1, listOf(
            files[0].copy(completed = true), files[1].copy(partial = PartialFileId("a.txt")),
        ))
        val outgoing = TestTransfers().apply {
            this.batch = UnfinishedTransfer(batchId, tls.laptop.fingerprint, false, 1, files)
        }
        records.batch = batch
        val prefix = "hel".encodeToByteArray()
        val original = "hello".encodeToByteArray()
        sink.retained = prefix
        sink.saved["published"] = byteArrayOf(1, 2)
        sink.hasSpace = false

        withReceiver { address ->
            val sender = tls.sender(transfers = outgoing)
            val sources = listOf(MemoryFile("published", ByteArray(2)), MemoryFile("a.txt", original))
            suspend fun resume() =
                sender.resume(listOf(address), tls.laptop.fingerprint, batchId, sources).last()

            assertEquals(SendEvent.Finished(SendOutcome.Refused(Refusal.NotEnoughSpace)), resume())
            assertEquals(
                ListenerEvent.Finished(listOf(ReceivedFile("published"), ReceivedFile("a.txt", ReceiveFailure.NotEnoughSpace))),
                lastEvent(),
            )
            assertEquals(batch, records.batch)
            assertContentEquals(prefix, sink.retained)
            assertEquals(0, sink.created)
            sink.hasSpace = true
            assertEquals(SendEvent.Finished(sent("published", "a.txt")), resume())
        }

        assertTrue(offers.isEmpty())
        assertContentEquals(byteArrayOf(1, 2), sink.saved["published"])
        assertContentEquals(original, sink.saved["a.txt"])
        assertEquals(null, records.batch)
        assertEquals(null, outgoing.batch)
    }

    @Test
    fun missingPartialStartsFromZeroAndOversizedPartialIsRejected() = transferTest {
        val file = TransferEntry(offer("a" to 5).files.single(), partial = PartialFileId("a"))
        val batch = UnfinishedTransfer(batchId, tls.phone.fingerprint, true, 1, listOf(file))
        assertEquals(listOf<Long?>(0L), ResumePlan(batch, sink).offsets)
        sink.retained = ByteArray(6)
        kotlin.test.assertFailsWith<IOException> { ResumePlan(batch, sink) }
    }

    @Test
    fun corruptedPrefixIsDiscardedAndOnlyThatFileIsResentFromZero() = transferTest {
        val entry = TransferEntry(offer("a" to 5).files.single())
        val outgoing = TestTransfers()
        outgoing.batch = UnfinishedTransfer(batchId, tls.laptop.fingerprint, false, 1, listOf(entry))
        records.batch = UnfinishedTransfer(batchId, tls.phone.fingerprint, true, 1,
            listOf(entry.copy(partial = PartialFileId("a"))))
        sink.retained = "bad".encodeToByteArray()
        withReceiver { address ->
            val result = tls.sender(transfers = outgoing).resume(
                listOf(address), tls.laptop.fingerprint, batchId,
                listOf(FileSource { MemoryFile("a", "hello".encodeToByteArray()) }),
            ).toList()
            assertEquals(listOf(3L, 0L), result.filterIsInstance<SendEvent.Sending>().map { it.progress.doneBytes })
            assertEquals(SendEvent.Finished(sent("a")), result.last())
        }
        assertTrue(offers.isEmpty())
        assertContentEquals("hello".encodeToByteArray(), sink.saved["a"])
        assertEquals(null, outgoing.batch)
        assertEquals(null, records.batch)
    }

    @Test
    fun resizedSourceNeedsFreshConsentWithoutResendingPublishedFiles() = transferTest {
        val entries = offer("done" to 2, "a" to 4).files.map { TransferEntry(it) }
        val outgoing = TestTransfers()
        outgoing.batch = UnfinishedTransfer(batchId, tls.laptop.fingerprint, false, 1, entries)
        records.batch = UnfinishedTransfer(batchId, tls.phone.fingerprint, true, 1, listOf(
            entries[0].copy(completed = true), entries[1].copy(partial = PartialFileId("a")),
        ))
        sink.retained = "old".encodeToByteArray()
        withReceiver { address ->
            val result = tls.sender(transfers = outgoing).resume(
                listOf(address), tls.laptop.fingerprint, batchId,
                listOf(MemoryFile("done", ByteArray(2)), FileSource { MemoryFile("a", "expanded".encodeToByteArray()) }),
            ).last()
            assertEquals(SendEvent.Finished(sent("done", "a")), result)
        }
        assertEquals(offer("a" to 8).files, offers.single().files)
        assertEquals(setOf("a"), sink.saved.keys)
        assertContentEquals("expanded".encodeToByteArray(), sink.saved["a"])
    }

    @Test
    fun missingFinalAcknowledgmentKeepsPublishedFilesForReconciliation() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                TransferChannel(it, Side.Sender).run {
                    send(offer("empty" to 0).copy(transferId = batchId))
                    receiveMessage()
                    send(FileStart(0))
                    send(FileEnd(EMPTY_SHA_256))
                    assertEquals(FileResult(true), receiveMessage())
                    // Disconnect before Complete, as when the last acknowledgment was lost.
                }
            }
            while (events.receive() !is ListenerEvent.Finished) continue
            assertEquals(batchId, records.batch?.id)
        }
    }

    @Test
    fun connectionLossReusesTheAcceptedIdAndSendsOnlyTheSuffix() = transferTest {
        val outgoing = TestTransfers()
        val requests = ConcurrentLinkedQueue<Offer>()
        tls.withServer(onConnection = { connection ->
            connection.greetAsServer()
            val channel = TransferChannel(connection, Side.Receiver)
            val request = assertIs<Offer>(channel.receiveMessage())
            requests += request
            if (requests.size == 1) {
                channel.send(Answer(Decision.Accepted))
                assertEquals(FileStart(0), channel.receiveMessage())
                assertIs<Incoming.Data>(channel.receive())
                connection.abort()
            } else {
                channel.send(Answer(Decision.Accepted, listOf(3L)))
                assertEquals(FileStart(0), channel.receiveMessage())
                val data = assertIs<Incoming.Data>(channel.receive())
                assertContentEquals("lo".encodeToByteArray(), data.bytes.copyOf(data.length))
                assertIs<FileEnd>(channel.receiveMessage())
                channel.send(FileResult(true))
                assertEquals(Complete, channel.receiveMessage())
            }
        }) { address ->
            val result = tls.sender(transfers = outgoing).send(
                listOf(address), tls.laptop.fingerprint, listOf(FileSource { MemoryFile("a", "hello".encodeToByteArray()) }),
            ).toList()
            assertEquals(SendEvent.Finished(sent("a")), result.last())
            assertEquals(1, result.filterIsInstance<SendEvent.WaitingForAnswer>().size)
        }
        assertEquals(2, requests.size)
        assertEquals(requests.first().copy(resume = true), requests.last())
        assertNull(outgoing.batch)
    }

    @Test
    fun cancelDuringBackoffStopsReconnectionAndDropsLocalCheckpoint() = transferTest {
        val outgoing = TestTransfers()
        val disconnected = CompletableDeferred<Unit>()
        val attempts = AtomicInteger()
        tls.withServer(onConnection = { connection ->
            attempts.incrementAndGet()
            connection.greetAsServer()
            val channel = TransferChannel(connection, Side.Receiver)
            channel.receiveMessage()
            channel.send(Answer(Decision.Accepted))
            channel.receiveMessage()
            connection.abort()
            disconnected.complete(Unit)
        }) { address ->
            val sending = launch {
                tls.sender(transfers = outgoing).send(listOf(address), tls.laptop.fingerprint, listOf(smallFile())).last()
            }
            disconnected.await()
            delay(200.milliseconds)
            assertTrue(sending.isActive)
            sending.cancelAndJoin()
            assertEquals(1, attempts.get())
            assertNull(outgoing.batch)
        }
    }

    @Test
    fun busyDuringReplacementRetriesOnlyTheNewOffer() = transferTest {
        val outgoing = TestTransfers()
        val entry = TransferEntry(offer("a" to 2).files.single())
        outgoing.batch = UnfinishedTransfer(batchId, tls.laptop.fingerprint, false, 1, listOf(entry))
        val attempts = AtomicInteger()
        tls.withServer(onConnection = { connection ->
            connection.greetAsServer()
            val channel = TransferChannel(connection, Side.Receiver)
            val request = assertIs<Offer>(channel.receiveMessage())
            when (attempts.incrementAndGet()) {
                1 -> {
                    assertTrue(request.resume)
                    channel.send(Answer(Decision.Accepted, listOf(1L)))
                    assertEquals(FileStart(0), channel.receiveMessage())
                    assertEquals(FileUnreadable, channel.receiveMessage())
                    assertEquals(Complete, channel.receiveMessage())
                }
                2 -> channel.send(Answer(Decision.Busy))
                else -> {
                    assertTrue(!request.resume)
                    assertEquals(5L, request.totalSize)
                    channel.send(Answer(Decision.Accepted))
                    assertEquals(FileStart(0), channel.receiveMessage())
                    assertIs<Incoming.Data>(channel.receive())
                    assertIs<FileEnd>(channel.receiveMessage())
                    channel.send(FileResult(true))
                    channel.receiveMessage()
                }
            }
        }) { address ->
            val result = tls.sender(transfers = outgoing).resume(
                listOf(address), tls.laptop.fingerprint, batchId,
                listOf(FileSource { MemoryFile("a", "hello".encodeToByteArray()) }),
            ).last()
            assertEquals(SendEvent.Finished(sent("a")), result)
        }
        assertEquals(3, attempts.get())
    }

    // Normal use

    @Test
    fun aFileArrivesUnchanged() = transferTest {
        val content = Random(seed = 1).nextBytes(3 * CHUNK_SIZE + 17)
        val outgoing = TestTransfers()
        withReceiver { address ->
            val seen = tls.sender(transfers = outgoing)
                .send(listOf(address), tls.laptop.fingerprint, listOf(MemoryFile("photo.jpg", content))).toList()
            assertEquals(SendEvent.WaitingForAnswer(listOf("photo.jpg")), seen.first())
            assertEquals(SendEvent.Finished(sent("photo.jpg")), seen.last())
            assertEquals(ListenerEvent.Finished(listOf(ReceivedFile("photo.jpg"))), awaitFinished())
        }
        val files = listOf(FileOffer(SafeFileName.from("photo.jpg"), content.size.toLong()))
        assertEquals(IncomingOffer(tls.phone.fingerprint, files), offers.single())
        assertEquals(1, outgoing.started)
        assertEquals(null, outgoing.batch)
        assertEquals(1, records.started)
        assertEquals(null, records.batch)
        assertContentEquals(content, sink.saved.getValue("photo.jpg"))
    }

    @Test
    fun anEmptyFileArrives() = transferTest {
        withReceiver { assertEquals(sent("empty"), send(it, MemoryFile("empty", ByteArray(0)))) }
        assertContentEquals(ByteArray(0), sink.saved.getValue("empty"))
    }

    // The receiver's answer

    @Test
    fun nothingIsWrittenWhenTheUserDeclines() = transferTest {
        withReceiver(shouldAccept = { false }) {
            assertEquals(SendOutcome.Refused(Refusal.Declined), send(it, smallFile()))
        }
        assertEquals(0, sink.created)
        assertEquals(0, records.started)
    }

    @Test
    fun nothingIsWrittenWhileTheUserDecides() = transferTest {
        withReceiver(shouldAccept = { assertEquals(0, sink.created); true }) {
            assertEquals(sent("a.txt"), send(it, smallFile()))
        }
    }

    @Test
    fun noAnswerCountsAsDeclined() = transferTest {
        withReceiver(decisionTimeout = 100.milliseconds, shouldAccept = { awaitCancellation() }) {
            assertEquals(SendOutcome.Refused(Refusal.Declined), send(it, smallFile()))
        }
        assertEquals(0, sink.created)
    }

    @Test
    fun aSecondFileIsRefusedWhileTheFirstOneWaits() = transferTest {
        val answer = CompletableDeferred<Boolean>()
        val asked = CompletableDeferred<Unit>()
        withReceiver(shouldAccept = { asked.complete(Unit); answer.await() }) { address ->
            val first = async { send(address, smallFile()) }
            asked.await()
            assertEquals(SendOutcome.Refused(Refusal.Busy), send(address, smallFile()))
            answer.complete(true)
            assertEquals(sent("a.txt"), first.await())
        }
    }

    @Test
    fun aFullDiskIsReportedToBothSides() = transferTest {
        sink.hasSpace = false
        withReceiver { assertEquals(SendOutcome.Refused(Refusal.NotEnoughSpace), send(it, smallFile())) }
        assertEquals(failed("a.txt", ReceiveFailure.NotEnoughSpace), lastEvent())
        assertEquals(0, sink.created)
    }

    @Test
    fun aFolderThatCannotBeWrittenIsReportedToBothSides() = transferTest {
        sink.canCreate = false
        withReceiver { assertEquals(SendOutcome.Refused(Refusal.CannotSave), send(it, smallFile())) }
        assertEquals(failed("a.txt", ReceiveFailure.CannotSave), lastEvent())
    }

    @Test
    fun aDiskErrorDuringTheTransferLeavesNothing() = transferTest {
        sink.failAfterBytes = CHUNK_SIZE
        withReceiver {
            assertEquals(notSent("big", SendProblem.Interrupted), send(it, MemoryFile("big", ByteArray(200 * CHUNK_SIZE))))
            assertEquals(failed("big", ReceiveFailure.CannotSave), awaitFailure())
        }
        sink.assertNothingLeft()
    }

    // A file that changes, and cancelling

    @Test
    fun aFileThatChangesSizeIsNotSaved() = transferTest {
        withReceiver { address ->
            for (claimedSize in listOf(5L, 500_000L)) {
                val file = MemoryFile("a.txt", ByteArray(100_000), claimedSize)
                assertEquals(notSent("a.txt", SendProblem.Unreadable), send(address, file))
                assertEquals(failed("a.txt", ReceiveFailure.Unreadable), awaitFailure())
            }
        }
        sink.assertNothingLeft()
    }

    @Test
    fun aFileThatCannotBeOpenedIsReported() = transferTest {
        withReceiver { assertEquals(notSent(null, SendProblem.Unreadable), send(it, FileSource { throw IOException("Gone") })) }
        assertTrue(offers.isEmpty())
    }

    @Test
    fun cancellingStopsBothSidesAndLeavesNothing() = transferTest {
        withReceiver { address ->
            val endless = EndlessFile()
            tls.sender().send(listOf(address), tls.laptop.fingerprint, listOf(endless)).first {
                it is SendEvent.Sending && it.progress.doneBytes > 0
            }
            assertTrue(endless.isClosed)
            assertEquals(failed("endless", ReceiveFailure.CancelledBySender), awaitFailure())
            // The receiver is free again.
            assertEquals(sent("a.txt"), send(address, smallFile()))
        }
        assertEquals(setOf("a.txt"), sink.saved.keys)
    }

    /** The other device stops reading, so our thread is stuck writing. */
    @Test
    fun cancellingWorksWhileTheReceiverIsFrozen() = transferTest {
        val frozen = CompletableDeferred<Unit>()
        tls.withServer(onConnection = {
            it.greetAsServer()
            TransferChannel(it, Side.Receiver).run {
                receiveMessage()
                send(Answer(Decision.Accepted))
            }
            frozen.complete(Unit)
            awaitCancellation()
        }) { address ->
            val sending = launch { send(address, EndlessFile()) }
            frozen.await()
            delay(500.milliseconds)
            withTimeout(3.seconds) { sending.cancelAndJoin() }
        }
    }

    @Test
    fun aStrangersReceiverGetsNothing() = transferTest {
        withReceiver { address ->
            val outcome = tls.sender().send(listOf(address), tls.stranger.fingerprint, listOf(smallFile())).last()
            val problem = ConnectOutcome.UntrustedPeer(tls.laptop.fingerprint)
            assertEquals(SendEvent.Finished(SendOutcome.NotConnected(problem)), outcome)
        }
        assertTrue(offers.isEmpty())
    }

    // Several files

    /** Somebody can copy the announcement of the laptop and add another address, so a wrong answer must not stop us. */
    @Test
    fun theRightLaptopIsFoundAmongWrongAddresses() = transferTest {
        val strangersOwn = TlsServer(InetSocketAddress("127.0.0.1", 0), tls.stranger, { true }, Dispatchers.IO)
        val strangerServing = launch { strangersOwn.serve { it.greetAsServer() } }
        val stranger = PeerAddress("127.0.0.1", strangersOwn.port)
        val nobody = PeerAddress("127.0.0.1", freeLoopbackPort())
        withReceiver { laptop ->
            assertEquals(sent("a.txt"), sendToAny(listOf(nobody, stranger, laptop)))
        }
        // "A different device answered" tells the user more than "No answer".
        assertEquals(
            SendOutcome.NotConnected(ConnectOutcome.UntrustedPeer(tls.stranger.fingerprint)),
            sendToAny(listOf(nobody, stranger, nobody)),
        )
        assertEquals(SendOutcome.NotConnected(ConnectOutcome.Unreachable), sendToAny(listOf(nobody, nobody)))
        strangerServing.cancelAndJoin()
    }

    @Test
    fun severalFilesArriveInOneTransfer() = transferTest {
        val files = List(5) { MemoryFile("$it.bin", Random(it).nextBytes(it * CHUNK_SIZE)) }
        withReceiver { address ->
            val seen = tls.sender().send(listOf(address), tls.laptop.fingerprint, files).toList()
            assertEquals(SendEvent.Finished(sent(*files.map { it.name }.toTypedArray())), seen.last())
        }
        assertEquals(files.map { it.name }, offers.single().files.map { it.name.value })
        files.forEach { assertContentEquals(it.content, sink.saved.getValue(it.name)) }
    }

    @Test
    fun progressCountsAllFilesTogether() = transferTest {
        val files = List(3) { SlowFile("$it", ByteArray(30 * CHUNK_SIZE)) }
        val total = 3L * 30 * CHUNK_SIZE
        withReceiver { address ->
            val seen = tls.sender().send(listOf(address), tls.laptop.fingerprint, files).toList()
                .filterIsInstance<SendEvent.Sending>().map { it.progress }
            assertEquals(TransferProgress("0", fileNumber = 1, fileCount = 3, doneBytes = 0, totalBytes = total), seen.first())
            assertEquals(setOf(1, 2, 3), seen.map { it.fileNumber }.toSet())
            assertEquals(seen.map { it.doneBytes }.sorted(), seen.map { it.doneBytes })
            seen.forEach { assertTrue(it.doneBytes in (it.fileNumber - 1) * total / 3..it.fileNumber * total / 3, "$it") }
        }
    }

    @Test
    fun oneBadFileDoesNotStopTheOthers() = transferTest {
        val files = listOf(
            smallFile("first"),
            FileSource { throw IOException("Gone") },
            MemoryFile("shrinks", ByteArray(5), claimedSize = 500_000),
            smallFile("last"),
        )
        withReceiver { address ->
            val expected = SendOutcome.Done(
                listOf(
                    SentFile("first"),
                    SentFile(null, SendProblem.Unreadable),
                    SentFile("shrinks", SendProblem.Unreadable),
                    SentFile("last"),
                ),
            )
            assertEquals(expected, send(address, files))
        }
        assertEquals(setOf("first", "last"), sink.saved.keys)
        val received = listOf(ReceivedFile("first"), ReceivedFile("shrinks", ReceiveFailure.Unreadable), ReceivedFile("last"))
        assertEquals(ListenerEvent.Finished(received), awaitFailure())
    }

    @Test
    fun savedFilesStayWhenTheRestIsCancelled() = transferTest {
        withReceiver { address ->
            tls.sender().send(listOf(address), tls.laptop.fingerprint, listOf(smallFile(), EndlessFile(Long.MAX_VALUE / 2))).first {
                it is SendEvent.Sending && it.progress.fileNumber == 2
            }
            val received = listOf(ReceivedFile("a.txt"), ReceivedFile("endless", ReceiveFailure.CancelledBySender))
            assertEquals(ListenerEvent.Finished(received), awaitFailure())
        }
        assertEquals(setOf("a.txt"), sink.saved.keys)
    }

    /** Without tcpNoDelay this takes more than 20 seconds on Android. On a Mac it makes no difference. */
    @Test
    fun hundredsOfSmallFilesAreFast() = transferTest {
        val files = List(500) { smallFile("$it.txt") }
        val time = withReceiverTimed { assertEquals(sent(*files.map { it.name }.toTypedArray()), send(it, files)) }
        assertEquals(500, sink.saved.size)
        assertTrue(time < 10.seconds, "Took $time")
    }

    /** Android needs about 50 milliseconds to open one file. */
    /** On Android, saving a small file mostly means waiting for the system. */
    @Test
    fun slowSavingDoesNotAddUp() = transferTest {
        sink.timeToCreate = { 30 }
        sink.timeToFinish = { 30 }
        val files = List(100) { smallFile("$it.txt") }
        val time = withReceiverTimed { assertEquals(sent(*files.map { it.name }.toTypedArray()), send(it, files)) }
        assertEquals(100, sink.saved.size)
        // One after the other, it would take 6 seconds.
        assertTrue(time < 3.seconds, "Took $time")
    }

    @Test
    fun eachFileGetsItsOwnResultWhenTheyFinishInAnotherOrder() = transferTest {
        sink.timeToFinish = { name -> if (name.length == 5) 60 else 1 }
        sink.cannotFinish = setOf("3.txt", "12.txt")
        val names = List(20) { "$it.txt" }
        withReceiver { address ->
            val expected = names.map { SentFile(it, if (it in sink.cannotFinish) SendProblem.NotSaved else null) }
            assertEquals(SendOutcome.Done(expected), send(address, names.map(::smallFile)))
            val received = names.map { ReceivedFile(it, if (it in sink.cannotFinish) ReceiveFailure.CannotSave else null) }
            assertEquals(ListenerEvent.Finished(received), awaitFinished())
        }
        assertEquals(names.toSet() - sink.cannotFinish, sink.saved.keys)
        sink.assertNoOpenFiles()
    }

    @Test
    fun aLaterFileThatCannotBeCreatedEndsTheTransfer() = transferTest {
        sink.cannotCreate = setOf("2.txt")
        val names = List(5) { "$it.txt" }
        withReceiver { address ->
            withTimeout(3.seconds) { send(address, names.map(::smallFile)) }
            val expected = names.map { ReceivedFile(it, if (it < "2.txt") null else ReceiveFailure.CannotSave) }
            assertEquals(ListenerEvent.Finished(expected), awaitFailure())
        }
        assertEquals(setOf("0.txt", "1.txt"), sink.saved.keys)
        sink.assertNoOpenFiles()
    }

    /** It is on the disk, so the user must hear about it. */
    @Test
    fun aCompleteFileStaysWhenTheConnectionIsLostBeforeItIsConfirmed() = transferTest {
        sink.timeToFinish = { 200 }
        withReceiver { address ->
            tls.connect(address).use {
                it.output.write(MessageCodec.encode(offer("a.txt" to 0, "b.txt" to 5)))
                assertEquals(accepted.toList(), it.input.readExactly(accepted.size).toList())
                it.output.write(MessageCodec.encode(FileStart(0)) + MessageCodec.encode(FileEnd(EMPTY_SHA_256)) + MessageCodec.encode(FileStart(1)))
            }
            val expected = listOf(ReceivedFile("a.txt"), ReceivedFile("b.txt", ReceiveFailure.Interrupted))
            assertEquals(ListenerEvent.Finished(expected), awaitFailure())
        }
        assertEquals(setOf("a.txt"), sink.saved.keys)
        sink.assertNoOpenFiles()
    }

    @Test
    fun aSenderThatDoesNotWaitForConfirmationsIsStopped() = transferTest {
        sink.timeToFinish = { 500 }
        val count = MAX_UNCONFIRMED_FILES + 1
        withReceiver { address ->
            tls.connect(address).use {
                it.output.write(MessageCodec.encode(offer(*Array(count + 1) { n -> "$n.txt" to 0L })))
                assertEquals(accepted.toList(), it.input.readExactly(accepted.size).toList())
                repeat(count) { n -> it.output.write(MessageCodec.encode(FileStart(n)) + MessageCodec.encode(FileEnd(EMPTY_SHA_256))) }
                awaitFailure()
            }
        }
        assertEquals(List(MAX_UNCONFIRMED_FILES) { "$it.txt" }.toSet(), sink.saved.keys)
        sink.assertNoOpenFiles()
    }

    @Test
    fun manyFilesAreOpenedQuickly() = transferTest {
        val files = List(500) { SlowToOpen("$it.txt") }
        val start = TimeSource.Monotonic.markNow()
        withReceiver { address ->
            val event = tls.sender().send(listOf(address), tls.laptop.fingerprint, files).first()
            assertEquals(SendEvent.WaitingForAnswer(files.map { it.name }), event)
        }
        val time = start.elapsedNow()
        assertTrue(time < 5.seconds, "Took $time")
        assertTrue(files.all { it.isClosed })
    }

    /** Every file is opened twice: for the offer, and when it is sent. */
    @Test
    fun slowOpeningDoesNotAddUpWhileSending() = transferTest {
        val files = List(100) { SlowToOpen("$it.txt", timeToOpen = 50) }
        val time = withReceiverTimed { assertEquals(sent(*files.map { it.name }.toTypedArray()), send(it, files)) }
        assertTrue(files.all { it.isClosed })
        // One after the other, the second time alone would take 5 seconds.
        assertTrue(time < 3.seconds, "Took $time")
    }

    @Test
    fun aFileThatIsDeletedAfterTheOfferIsReported() = transferTest {
        val opens = AtomicInteger()
        val deleted = FileSource {
            if (opens.incrementAndGet() > 1) throw IOException("The file is gone")
            MemoryFile("gone.txt", ByteArray(5))
        }
        withReceiver { address ->
            val expected = listOf(SentFile("a.txt"), SentFile("gone.txt", SendProblem.Unreadable), SentFile("b.txt"))
            val outcome = withTimeout(3.seconds) { send(address, listOf(smallFile(), deleted, smallFile("b.txt"))) }
            assertEquals(SendOutcome.Done(expected), outcome)
        }
        assertEquals(setOf("a.txt", "b.txt"), sink.saved.keys)
        sink.assertNoOpenFiles()
    }

    @Test
    fun filesOpenedAheadAreClosedWhenTheUserCancels() = transferTest {
        val next = List(20) { SlowToOpen("$it.txt") }
        withReceiver { address ->
            val sending = launch { send(address, listOf(EndlessFile(size = 1_000_000_000_000)) + next) }
            awaitFirstBytes()
            delay(100.milliseconds)
            sending.cancelAndJoin()
        }
        assertTrue(next.first().opened > 1, "Nothing was opened ahead")
        assertTrue(next.all { it.isClosed })
    }

    @Test
    fun cancellingWhileFilesAreOpenedStopsSoon() = transferTest {
        val files = List(500) { SlowToOpen("$it.txt") }
        withReceiver { address ->
            val sending = launch { send(address, files) }
            delay(200.milliseconds)
            withTimeout(1.seconds) { sending.cancelAndJoin() }
        }
        assertTrue(files.count { it.isClosed } < files.size)
    }

    @Test
    fun bothDevicesCanSendAtTheSameTime() = transferTest {
        fun files(seed: Int) =
            List(500) { smallFile("$it.txt") } + MemoryFile("big", Random(seed).nextBytes(100 * CHUNK_SIZE + 1))
        val fromPhone = files(seed = 1)
        val fromLaptop = files(seed = 2)
        val expected = sent(*fromPhone.map { it.name }.toTypedArray())
        val laptopAsked = CompletableDeferred<Unit>()
        val phoneAsked = CompletableDeferred<Unit>()
        val phoneSink = MemorySink()
        val phoneReceiver = FileReceiver(
            sink = phoneSink,
            trustedKeys = MutableStateFlow(setOf(tls.laptop.fingerprint)),
            shouldAccept = { phoneAsked.complete(Unit); laptopAsked.await(); true },
            onEvent = {},
        )
        withReceiver(shouldAccept = { laptopAsked.complete(Unit); phoneAsked.await(); true }) { laptop ->
            val onConnection: suspend (SecureConnection) -> Unit = { it.greetAsServer(); phoneReceiver.receiveFrom(it) }
            tls.withServer(onConnection, host = tls.phone, guest = tls.laptop) { phone ->
                val toLaptop = async { send(laptop, fromPhone) }
                val toPhone = tls.sender(from = tls.laptop).send(listOf(phone), tls.phone.fingerprint, fromLaptop).last()
                assertEquals(SendEvent.Finished(expected), toPhone)
                assertEquals(expected, toLaptop.await())
            }
        }
        for ((files, saved) in listOf(fromPhone to sink.saved, fromLaptop to phoneSink.saved)) {
            assertEquals(501, saved.size)
            assertContentEquals(files.last().content, saved["big"])
        }
    }

    // A sender that leaves, or misbehaves, while the user decides

    @Test
    fun theQuestionClosesWhenTheSenderCancels() = transferTest {
        val question = Question()
        withReceiver(shouldAccept = question::ask) { address ->
            tls.sender().send(listOf(address), tls.laptop.fingerprint, listOf(smallFile())).first { it is SendEvent.WaitingForAnswer }
            question.awaitClosed()
            assertEquals(failed("a.txt", ReceiveFailure.CancelledBySender), awaitFailure())
            // The receiver is free again.
            question.answer = true
            assertEquals(sent("a.txt"), send(address, smallFile()))
        }
        assertEquals(1, sink.created)
    }

    /** For example when the system stops the other app. */
    @Test
    fun theQuestionClosesWhenTheConnectionIsLost() = transferTest {
        val question = Question()
        withReceiver(shouldAccept = question::ask) { address ->
            tls.connect(address).use {
                TransferChannel(it, Side.Sender).send(offer("a.txt" to 5))
                question.asked.await()
            }
            question.awaitClosed()
            assertEquals(failed("a.txt", ReceiveFailure.Interrupted), awaitFailure())
        }
        assertEquals(0, sink.created)
    }

    /** A reset is ruder than a normal end: Java then closes our own socket too. */
    @Test
    fun theQuestionClosesWhenTheConnectionIsReset() = transferTest {
        val question = Question()
        withReceiver(shouldAccept = question::ask) { address ->
            Socket(address.host, address.port).use { rawSocket ->
                val connection = TlsHandshaker(tls.phone, isTrusted = { true }).secure(rawSocket, TlsRole.Client)
                connection.greetAsClient()
                TransferChannel(connection, Side.Sender).send(offer("a.txt" to 5))
                question.asked.await()
                rawSocket.setSoLinger(true, 0)
            }
            question.awaitClosed()
            assertEquals(failed("a.txt", ReceiveFailure.Interrupted), withTimeout(3.seconds) { awaitFailure() })
        }
        assertEquals(0, sink.created)
    }

    @Test
    fun aSenderThatDoesNotWaitForTheAnswerIsRefused() = transferTest {
        val start = MessageCodec.encode(FileStart(0))
        val attacks = mapOf(
            "starts the file" to start + data(5),
            "sends data" to data(5),
            "offers again" to MessageCodec.encode(offer("b.txt" to 1)),
            "answers itself" to MessageCodec.encode(Answer(Decision.Accepted)),
        )
        for ((name, bytes) in attacks) {
            val question = Question()
            withReceiver(shouldAccept = question::ask) { address ->
                tls.connect(address).use {
                    TransferChannel(it, Side.Sender).send(offer("a.txt" to 5))
                    question.asked.await()
                    it.output.write(bytes)
                    question.awaitClosed()
                    assertTrue(it.isClosedByPeer(), name)
                }
                assertEquals(failed("a.txt", ReceiveFailure.Interrupted), awaitFailure(), name)
            }
        }
        assertEquals(0, sink.created)
    }

    /** The waiting time for the user is long. It must not count for the sender after that. */
    @Test
    fun aSenderThatIsSilentAfterTheAnswerIsGivenUp() = transferTest {
        withReceiver(idleTimeout = 300.milliseconds) { address ->
            for (startsTheFile in listOf(false, true)) {
                tls.connect(address).use {
                    TransferChannel(it, Side.Sender).run {
                        send(offer("a.txt" to 5))
                        assertEquals(Answer(Decision.Accepted), receiveMessage())
                        if (startsTheFile) send(FileStart(0))
                    }
                    withTimeout(3.seconds) { assertEquals(failed("a.txt", ReceiveFailure.Interrupted), awaitFailure()) }
                }
            }
        }
        sink.assertNothingLeft()
    }

    @Test
    fun aDeclinedSenderThatDoesNotLeaveBlocksNobody() = transferTest {
        var answer = false
        withReceiver(shouldAccept = { answer }) { address ->
            tls.connect(address).use {
                TransferChannel(it, Side.Sender).run {
                    send(offer("a.txt" to 5))
                    assertEquals(Answer(Decision.Declined), receiveMessage())
                }
                answer = true
                assertTrue(it.isClosedByPeer())
                withTimeout(3.seconds) { assertEquals(sent("b.txt"), send(address, smallFile("b.txt"))) }
            }
        }
    }

    // The receiver cancels

    @Test
    fun theReceiverCanCancelDuringAFile() = transferTest {
        withReceiver { address ->
            val endless = EndlessFile()
            val sending = async { send(address, endless) }
            awaitFirstBytes()
            receiver.cancel()
            withTimeout(3.seconds) {
                assertEquals(failed("endless", ReceiveFailure.CancelledByReceiver), awaitFailure())
                assertEquals(notSent("endless", SendProblem.CancelledByReceiver), sending.await())
            }
            assertTrue(endless.isClosed)
            // Both are free again.
            assertEquals(sent("a.txt"), send(address, smallFile()))
        }
        assertEquals(setOf("a.txt"), sink.saved.keys)
        assertEquals(2, sink.created)
    }

    @Test
    fun savedFilesStayWhenTheReceiverCancels() = transferTest {
        withReceiver { address ->
            val sending = async { send(address, listOf(smallFile(), EndlessFile(size = 1_000_000_000_000), smallFile("b.txt"))) }
            while (sink.saved.isEmpty()) delay(10.milliseconds)
            awaitFirstBytes()
            receiver.cancel()
            val cancelled = SendProblem.CancelledByReceiver
            val expected = listOf(SentFile("a.txt"), SentFile("endless", cancelled), SentFile("b.txt", cancelled))
            assertEquals(SendOutcome.Done(expected), withTimeout(3.seconds) { sending.await() })
        }
        assertEquals(setOf("a.txt"), sink.saved.keys)
    }

    /** The sender neither sends nor listens, so our message changes nothing. */
    @Test
    fun theReceiverCanCancelWhileTheSenderIsFrozen() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                TransferChannel(it, Side.Sender).run {
                    send(offer("a.txt" to 5))
                    receiveMessage()
                    send(FileStart(0))
                    sendData("hel".encodeToByteArray(), 3)
                }
                while (events.receive() !is ListenerEvent.Receiving) continue
                receiver.cancel()
                withTimeout(3.seconds) {
                    assertEquals(failed("a.txt", ReceiveFailure.CancelledByReceiver), awaitFailure())
                    assertEquals(null, records.batch)
                    assertEquals(null, sink.retained)
                }
                withTimeout(3.seconds) { while (send(address, smallFile("b.txt")) != sent("b.txt")) delay(50.milliseconds) }
            }
        }
        assertEquals(setOf("b.txt"), sink.saved.keys)
    }

    /** Its data is still on the way while our message arrives. A connection that closes too early would lose it. */
    @Test
    fun aSlowSenderStillHearsThatTheReceiverCancelled() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                TransferChannel(it, Side.Sender).run {
                    send(offer("a.txt" to Long.MAX_VALUE))
                    receiveMessage()
                    send(FileStart(0))
                    while (events.receive() !is ListenerEvent.Receiving) continue
                    receiver.cancel()
                    repeat(5) {
                        sendData(ByteArray(CHUNK_SIZE), CHUNK_SIZE)
                        delay(20.milliseconds)
                    }
                    assertEquals(Cancel, receiveMessage())
                    assertEquals(failed("a.txt", ReceiveFailure.CancelledByReceiver), awaitFailure())
                    assertEquals(null, records.batch)
                    assertEquals(null, sink.retained)
                }
            }
        }
        sink.assertNothingLeft()
    }

    @Test
    fun cancellingWithoutATransferChangesNothing() = transferTest {
        withReceiver { address ->
            receiver.cancel()
            assertEquals(sent("a.txt"), send(address, smallFile()))
            receiver.cancel()
            assertEquals(sent("b.txt"), send(address, smallFile("b.txt")))
        }
    }

    /** Between files, during a file, before the first one, after the last one: any moment must be safe. */
    @Test
    fun cancellingAtAnyMomentLeavesBothSidesReady() = transferTest {
        val random = Random(seed = 8)
        val content = random.nextBytes(200_000)
        sink.timeToCreate = { 2 }
        sink.timeToFinish = { 5 }
        withReceiver { address ->
            repeat(40) { round ->
                val names = List(20) { "$round-$it" }
                val sending = async { send(address, names.map { MemoryFile(it, content) }) }
                delay(random.nextLong(60).milliseconds)
                if (random.nextBoolean()) {
                    receiver.cancel()
                    val files = assertIs<SendOutcome.Done>(withTimeout(3.seconds) { sending.await() }).files
                    // Whatever the sender calls sent is really there.
                    files.filter { it.problem == null }.forEach { assertTrue(it.name in sink.saved, it.name) }
                } else {
                    withTimeout(3.seconds) { sending.cancelAndJoin() }
                }
                // The receiver may need a moment to notice that the sender is gone.
                withTimeout(3.seconds) { while (send(address, smallFile("ok$round")) != sent("ok$round")) delay(5.milliseconds) }
                sink.saved.clear()
            }
        }
        sink.assertNoOpenFiles()
    }

    // A receiver that misbehaves

    @Test
    fun aReceiverThatBreaksTheRulesGetsNoMoreData() = transferTest {
        val accept = MessageCodec.encode(Answer(Decision.Accepted))
        val attacks = mapOf(
            "cancels instead of answering" to MessageCodec.encode(Cancel),
            "confirms a file that it does not have yet" to accept + MessageCodec.encode(FileResult(isSaved = true)),
            "sends a file of its own" to accept + MessageCodec.encode(FileStart(0)),
            "sends data" to accept + data(5),
            "sends an unknown type" to accept + byteArrayOf(99, 0, 0, 0, 1, 0),
        )
        for ((name, bytes) in attacks) {
            tls.withServer(onConnection = {
                it.greetAsServer()
                TransferChannel(it, Side.Receiver).receiveMessage()
                it.output.write(bytes)
                TransferChannel(it, Side.Receiver).skipUntilClosed()
            }) { address ->
                val outcome = withTimeout(3.seconds) { send(address, EndlessFile()) }
                assertEquals(notSent("endless", SendProblem.Interrupted), outcome, name)
            }
        }
    }

    @Test
    fun aReceiverThatNeverConfirmsIsGivenUp() = transferTest {
        var complete = 0
        tls.withServer(onConnection = {
            it.greetAsServer()
            TransferChannel(it, Side.Receiver).run {
                receiveMessage()
                send(Answer(Decision.Accepted))
                try {
                    while (true) if ((receive() as? Incoming.Control)?.message is FileEnd) complete++
                } catch (_: IOException) {
                    // The sender has given up.
                }
            }
        }) { address ->
            val files = List(20) { smallFile("$it.txt") }
            val events = tls.sender(idleTimeout = 300.milliseconds).send(listOf(address), tls.laptop.fingerprint, files)
            val last = withTimeout(3.seconds) { events.last() }
            assertEquals(SendEvent.Finished(SendOutcome.Done(files.map { SentFile(it.name, SendProblem.Interrupted) })), last)
        }
        assertEquals(MAX_UNCONFIRMED_FILES, complete)
    }

    /** During a long file, the receiver has nothing to say. That is not a problem. */
    @Test
    fun aLongFileIsNotGivenUp() = transferTest {
        withReceiver { address ->
            val file = SlowFile("film.mp4", ByteArray(60 * CHUNK_SIZE))
            val events = tls.sender(idleTimeout = 200.milliseconds).send(listOf(address), tls.laptop.fingerprint, listOf(file))
            assertEquals(SendEvent.Finished(sent("film.mp4")), events.last())
        }
    }

    // A device that is removed while it is connected

    @Test
    fun removingTheSenderStopsItsTransfer() = transferTest {
        withReceiver { address ->
            val sending = async { send(address, EndlessFile()) }
            awaitFirstBytes()
            trustedKeys.value = emptySet()
            assertEquals(failed("endless", ReceiveFailure.Interrupted), awaitFailure())
            assertEquals(null, sink.retained)
            assertEquals(null, records.batch)
            assertEquals(notSent("endless", SendProblem.Interrupted), sending.await())
        }
        sink.assertNothingLeft()
    }

    @Test
    fun removingTheSenderTakesItsQuestionAway() = transferTest {
        val asked = CompletableDeferred<Unit>()
        val takenAway = CompletableDeferred<Unit>()
        val shouldAccept: suspend (IncomingOffer) -> Boolean = {
            asked.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                // Slow enough that the connection is always gone first.
                withContext(NonCancellable) { delay(200.milliseconds) }
                takenAway.complete(Unit)
            }
        }
        withReceiver(shouldAccept = shouldAccept) { address ->
            val sending = async { send(address, smallFile()) }
            asked.await()
            trustedKeys.value = emptySet()
            withTimeout(3.seconds) {
                takenAway.await()
                sending.await()
            }
            // The user removed the device, so there is nothing to report.
            assertNull(withTimeoutOrNull(300.milliseconds) { events.receive() })
        }
        assertEquals(0, sink.created)
    }

    /** It passed the key check earlier, and must not keep that right. */
    @Test
    fun aRemovedDeviceThatIsStillConnectedCannotSend() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                trustedKeys.value = emptySet()
                it.setIdleTimeout(3.seconds)
                assertTrue(it.isClosedByPeer())
            }
        }
        assertTrue(offers.isEmpty())
    }

    @Test
    fun removingAnotherDeviceDoesNotStopATransfer() = transferTest {
        trustedKeys.value += tls.stranger.fingerprint
        val shouldAccept: suspend (IncomingOffer) -> Boolean = {
            trustedKeys.value -= tls.stranger.fingerprint
            delay(100.milliseconds)
            true
        }
        withReceiver(shouldAccept = shouldAccept) { assertEquals(sent("a.txt"), send(it, smallFile())) }
    }

    // Attacks from a device that is trusted, but sends bad data

    @Test
    fun aDamagedFileIsNotSavedAndTheNextOneStillArrives() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                TransferChannel(it, Side.Sender).run {
                    send(offer("bad.txt" to 5, "empty.txt" to 0))
                    assertEquals(Answer(Decision.Accepted), receiveMessage())
                    send(FileStart(0))
                    sendData("hello".encodeToByteArray(), 5)
                    send(FileEnd("0".repeat(64)))
                    assertEquals(FileResult(isSaved = false), receiveMessage())
                    send(FileStart(1))
                    send(FileEnd(FileHash().finish()))
                    assertEquals(FileResult(isSaved = true), receiveMessage())
                    send(Complete)
                }
            }
            val received = listOf(ReceivedFile("bad.txt", ReceiveFailure.Damaged), ReceivedFile("empty.txt"))
            assertEquals(ListenerEvent.Finished(received), awaitFailure())
        }
        assertEquals(setOf("empty.txt"), sink.saved.keys)
    }

    @Test
    fun interruptionKeepsOnlyTheRecordedPartialFile() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                TransferChannel(it, Side.Sender).run {
                    send(offer("a.txt" to 5).copy(transferId = java.util.UUID.randomUUID().toString()))
                    receiveMessage()
                    send(FileStart(0))
                    sendData("hel".encodeToByteArray(), 3)
                }
            }
            assertEquals(failed("a.txt", ReceiveFailure.Interrupted).copy(awaitingResume = true), awaitFailure())
        }
        sink.assertNothingLeft()
        assertEquals(tls.phone.fingerprint, records.batch?.peer)
        assertEquals(PartialFileId("a.txt"), records.active)
        assertContentEquals("hel".encodeToByteArray(), sink.retained)
    }

    /** These skip our own rules, and write the forbidden bytes straight to the connection. */
    @Test
    fun breakingTheRulesEndsTheTransferAndSavesNothing() = transferTest {
        val start = MessageCodec.encode(FileStart(0))
        val end = MessageCodec.encode(FileEnd("0".repeat(64)))
        val attacks = mapOf(
            "more data than offered" to start + data(6),
            "data before the file starts" to data(5),
            "the wrong file" to MessageCodec.encode(FileStart(1)),
            "an end that comes too early" to start + data(4) + end,
            "complete without the file" to MessageCodec.encode(Complete),
            "a second offer" to MessageCodec.encode(offer("b.txt" to 1)),
            "a message only the receiver may send" to MessageCodec.encode(FileResult(isSaved = true)),
            "an unknown type" to byteArrayOf(99, 0, 0, 0, 1, 0),
            "a huge length" to byteArrayOf(4, 127, -1, -1, -1),
        )
        withReceiver { address ->
            for ((name, bytes) in attacks) {
                tls.connect(address).use {
                    TransferChannel(it, Side.Sender).run {
                        send(offer("a.txt" to 5))
                        receiveMessage()
                    }
                    it.output.write(bytes)
                    assertTrue(it.isClosedByPeer(), name)
                }
                assertEquals(failed("a.txt", ReceiveFailure.Interrupted), awaitFailure(), name)
            }
            assertEquals(sent("a.txt"), send(address, smallFile()))
        }
        assertEquals(setOf("a.txt"), sink.saved.keys)
    }

    @Test
    fun aDangerousNameIsCleanedBeforeTheUserSeesIt() = transferTest {
        val dangerous = "../../.ssh/authorized_keys"
        withReceiver { address ->
            tls.connect(address).use {
                it.output.write(rawOffer("""{"files":[{"name":"$dangerous","size":0}]}"""))
                it.input.read()
            }
        }
        assertEquals(SafeFileName.from(dangerous), offers.single().files.single().name)
    }

    @Test
    fun anAppWithTheOldProtocolIsRefused() = transferTest {
        withReceiver { address ->
            tls.connectWithoutGreeting(address).use {
                it.output.write(3)
                assertEquals(4, it.input.read())
                assertTrue(it.isClosedByPeer())
            }
        }
        assertTrue(offers.isEmpty())
    }

    @Test
    fun brokenOffersNeverReachTheUser() = transferTest {
        val broken = listOf(
            data(5),
            MessageCodec.encode(FileStart(0)),
            rawOffer("""{"files":[]}"""),
            rawOffer("""{"files":[{"name":"a","size":-1}]}"""),
            rawOffer("""{"files":[{"name":"a","size":${Long.MAX_VALUE}},{"name":"b","size":1}]}"""),
            rawOffer("""{"files":[{"name":"${"a".repeat(1025)}","size":1}]}"""),
            byteArrayOf(1, 127, 0, 0, 0),
        )
        withReceiver { address ->
            broken.forEach { bytes ->
                tls.connect(address).use {
                    it.output.write(bytes)
                    assertTrue(it.isClosedByPeer(), bytes.decodeToString().take(80))
                }
            }
            assertTrue(offers.isEmpty())
            assertEquals(sent("a.txt"), send(address, smallFile()))
        }
        assertEquals(1, sink.created)
    }

    // Helpers

    private fun sent(vararg names: String) = SendOutcome.Done(names.map { SentFile(it) })

    private fun notSent(name: String?, problem: SendProblem) = SendOutcome.Done(listOf(SentFile(name, problem)))

    private fun failed(name: String, reason: ReceiveFailure) = ListenerEvent.Finished(listOf(ReceivedFile(name, reason)))

    private fun offer(vararg files: Pair<String, Long>) =
        Offer(files.map { (name, size) -> FileOffer(SafeFileName.from(name), size) })

    private val accepted = MessageCodec.encode(Answer(Decision.Accepted))

    private fun InputStream.readExactly(count: Int) = ByteArray(count).also { DataInputStream(this).readFully(it) }

    private fun data(length: Int) = FrameHeader.forFileData(length).toBytes() + ByteArray(length)

    /** An offer that our own code would refuse to create. */
    private fun rawOffer(json: String): ByteArray {
        val payload = json.encodeToByteArray()
        return ByteArrayOutputStream().also {
            DataOutputStream(it).run {
                writeByte(1)
                writeInt(payload.size)
                write(payload)
            }
        }.toByteArray()
    }

    private fun SecureConnection.isClosedByPeer() = try {
        input.read() == -1
    } catch (_: SocketTimeoutException) {
        false
    } catch (_: IOException) {
        true
    }

    private fun smallFile(name: String = "a.txt") = MemoryFile(name, "hello".encodeToByteArray())

    private suspend fun send(address: PeerAddress, file: FileSource): SendOutcome = send(address, listOf(file))

    private suspend fun sendToAny(addresses: List<PeerAddress>): SendOutcome =
        assertIs<SendEvent.Finished>(tls.sender().send(addresses, tls.laptop.fingerprint, listOf(smallFile())).last()).outcome

    private suspend fun send(address: PeerAddress, files: List<FileSource>): SendOutcome =
        assertIs<SendEvent.Finished>(tls.sender().send(listOf(address), tls.laptop.fingerprint, files).last()).outcome

    private fun lastEvent() = generateSequence { events.tryReceive().getOrNull() }.last()

    private suspend fun awaitFirstBytes() {
        while (true) events.receive().let { if (it is ListenerEvent.Receiving && it.progress.doneBytes > 0) return }
    }

    /** The sender finishes a moment earlier. Closing the receiver right then would interrupt its last step. */
    private suspend fun awaitFinished(): ListenerEvent {
        while (true) events.receive().let { if (it is ListenerEvent.Finished) return it }
    }

    private suspend fun awaitFailure(): ListenerEvent {
        while (true) events.receive().let { if (it is ListenerEvent.Finished && it.files.any { file -> file.failure != null }) return it }
    }

    private suspend fun withReceiver(
        decisionTimeout: Duration = 10.seconds,
        idleTimeout: Duration = 10.seconds,
        shouldAccept: suspend (IncomingOffer) -> Boolean = { true },
        test: suspend (PeerAddress) -> Unit,
    ) {
        receiver = FileReceiver(sink, trustedKeys, { offers += it; shouldAccept(it) }, { events.send(it) }, decisionTimeout, idleTimeout, records)
        tls.withServer(onConnection = { it.greetAsServer(); receiver.receiveFrom(it) }, test = test)
    }

    private suspend fun withReceiverTimed(test: suspend (PeerAddress) -> Unit): Duration {
        val start = TimeSource.Monotonic.markNow()
        withReceiver(test = test)
        return start.elapsedNow()
    }

    private fun transferTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withContext(Dispatchers.IO) { withTimeout(20.seconds, block) }
    }

    /** Stays open until [answer] is set before it is asked, or until it is taken away. */
    private class Question {
        val asked = CompletableDeferred<Unit>()
        private val closed = CompletableDeferred<Unit>()
        @Volatile var answer: Boolean? = null

        suspend fun ask(@Suppress("UNUSED_PARAMETER") offer: IncomingOffer): Boolean {
            asked.complete(Unit)
            return try {
                answer ?: awaitCancellation()
            } finally {
                closed.complete(Unit)
            }
        }

        suspend fun awaitClosed() = withTimeout(3.seconds) { closed.await() }
    }

    /** Takes about 0.3 seconds, so there is progress to report for each file. */
    private class SlowFile(name: String, content: ByteArray) : FileSource {
        private val file = MemoryFile(name, content)

        override fun open() = object : OpenFile by file {
            override fun read(buffer: ByteArray): Int {
                Thread.sleep(10)
                return file.read(buffer)
            }
        }
    }

    private class SlowToOpen(val name: String, private val timeToOpen: Long = 20) : FileSource {
        private val opens = AtomicInteger()
        private val closes = AtomicInteger()
        val opened: Int get() = opens.get()
        val isClosed: Boolean get() = opened > 0 && closes.get() == opened

        override fun open(): OpenFile {
            Thread.sleep(timeToOpen)
            opens.incrementAndGet()
            val file = MemoryFile(name, ByteArray(5))
            return object : OpenFile by file {
                override fun close() {
                    closes.incrementAndGet()
                }
            }
        }
    }

    private class MemoryFile(
        override val name: String,
        val content: ByteArray,
        claimedSize: Long = content.size.toLong(),
    ) : FileSource, OpenFile {
        override val size = claimedSize
        private val input = content.inputStream()
        override fun open() = this
        override fun read(buffer: ByteArray) = input.read(buffer)
        override fun close() = Unit
    }

    private class EndlessFile(override val size: Long = Long.MAX_VALUE) : FileSource, OpenFile {
        @Volatile var isClosed = false
        override val name = "endless"
        override fun open() = this
        override fun read(buffer: ByteArray) = buffer.size
        override fun close() {
            isClosed = true
        }
    }

    private class MemorySink : FileSink, PartialFiles {
        override fun read(id: PartialFileId) = retained?.let { MemoryFile(id.value, it) }
        override fun reopen(id: PartialFileId, name: SafeFileName): IncomingFile? =
            retained?.let { bytes -> retained = null; create(name).also { it.write(bytes, bytes.size) } }
        override fun delete(id: PartialFileId) { retained = null }

        var retained: ByteArray? = null
        val saved: MutableMap<String, ByteArray> = ConcurrentHashMap()
        private val open = ConcurrentLinkedQueue<IncomingFile>()
        private val creations = AtomicInteger()
        val created: Int get() = creations.get()
        @Volatile var timeToCreate = { 0L }
        @Volatile var timeToFinish: (String) -> Long = { 0L }
        @Volatile var cannotFinish = emptySet<String>()
        @Volatile var cannotCreate = emptySet<String>()
        @Volatile var hasSpace = true
        @Volatile var canCreate = true
        @Volatile var failAfterBytes = Int.MAX_VALUE

        fun assertNothingLeft() {
            assertEquals(emptySet<String>(), saved.keys)
            assertNoOpenFiles()
        }

        fun assertNoOpenFiles() = assertTrue(open.isEmpty(), "A partial file was not deleted")

        // The endless file only tests cancelling, so its size does not matter here.
        override fun hasSpaceFor(size: Long) = hasSpace

        override fun create(name: SafeFileName): IncomingFile {
            if (!canCreate || name.value in cannotCreate) throw IOException("Cannot write here")
            creations.incrementAndGet()
            Thread.sleep(timeToCreate())
            return object : IncomingFile {
                override val id = PartialFileId(name.value)
                override fun keep() { retained = content.toByteArray() }
                private val content = ByteArrayOutputStream()
                private var written = 0L
                override fun write(buffer: ByteArray, count: Int) {
                    written += count
                    if (written > failAfterBytes) throw IOException("Disk full")
                    if (name.value != "endless") content.write(buffer, 0, count)
                }
                override fun finish(): SafeFileName {
                    Thread.sleep(timeToFinish(name.value))
                    if (name.value in cannotFinish) throw IOException("Cannot save")
                    saved[name.value] = content.toByteArray()
                    return name
                }
                override fun close() {
                    open.remove(this)
                }
            }.also(open::add)
        }
    }
}
