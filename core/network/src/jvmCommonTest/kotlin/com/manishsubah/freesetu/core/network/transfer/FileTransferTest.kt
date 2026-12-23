package com.manishsubah.freesetu.core.network.transfer

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.FileSink
import com.manishsubah.freesetu.core.domain.FileSource
import com.manishsubah.freesetu.core.domain.IncomingFile
import com.manishsubah.freesetu.core.domain.ListenerEvent
import com.manishsubah.freesetu.core.domain.OpenFile
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.ReceiveFailure
import com.manishsubah.freesetu.core.domain.Refusal
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.domain.SendEvent
import com.manishsubah.freesetu.core.domain.SendOutcome
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsFixture
import com.manishsubah.freesetu.core.network.tls.greetAsServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class FileTransferTest {

    private val tls = TlsFixture()
    private val sink = MemorySink()
    private val events = Channel<ListenerEvent>(Channel.UNLIMITED)
    private val offers = ConcurrentLinkedQueue<FileOffer>()

    // Normal use

    @Test
    fun aFileArrivesUnchanged() = transferTest {
        val content = Random(seed = 1).nextBytes(3 * CHUNK_SIZE + 17)
        withReceiver { address ->
            val seen = tls.sender().send(address, tls.laptop.fingerprint, MemoryFile("photo.jpg", content)).toList()
            assertEquals(SendEvent.WaitingForAnswer("photo.jpg"), seen.first())
            assertEquals(SendEvent.Finished(SendOutcome.Sent("photo.jpg")), seen.last())
        }
        assertEquals(listOf(FileOffer(SafeFileName.from("photo.jpg"), content.size.toLong())), offers.toList())
        assertContentEquals(content, sink.saved.getValue("photo.jpg"))
        assertEquals(ListenerEvent.Received("photo.jpg"), lastEvent())
    }

    @Test
    fun anEmptyFileArrives() = transferTest {
        withReceiver { assertEquals(SendOutcome.Sent("empty"), send(it, MemoryFile("empty", ByteArray(0)))) }
        assertContentEquals(ByteArray(0), sink.saved.getValue("empty"))
    }

    // The receiver's answer

    @Test
    fun nothingIsWrittenWhenTheUserDeclines() = transferTest {
        withReceiver(shouldAccept = { false }) {
            assertEquals(SendOutcome.Refused(Refusal.Declined), send(it, smallFile()))
        }
        assertEquals(0, sink.created)
    }

    @Test
    fun nothingIsWrittenWhileTheUserDecides() = transferTest {
        withReceiver(shouldAccept = { assertEquals(0, sink.created); true }) {
            assertEquals(SendOutcome.Sent("a.txt"), send(it, smallFile()))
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
            assertEquals(SendOutcome.Sent("a.txt"), first.await())
        }
    }

    @Test
    fun aFullDiskIsReportedToBothSides() = transferTest {
        sink.hasSpace = false
        withReceiver { assertEquals(SendOutcome.Refused(Refusal.NotEnoughSpace), send(it, smallFile())) }
        assertEquals(ListenerEvent.ReceiveFailed("a.txt", ReceiveFailure.NotEnoughSpace), lastEvent())
        assertEquals(0, sink.created)
    }

    @Test
    fun aFolderThatCannotBeWrittenIsReportedToBothSides() = transferTest {
        sink.canCreate = false
        withReceiver { assertEquals(SendOutcome.NotSaved, send(it, smallFile())) }
        assertEquals(ListenerEvent.ReceiveFailed("a.txt", ReceiveFailure.CannotSave), lastEvent())
    }

    @Test
    fun aDiskErrorDuringTheTransferLeavesNothing() = transferTest {
        sink.failAfterBytes = CHUNK_SIZE
        withReceiver {
            assertEquals(SendOutcome.Interrupted, send(it, MemoryFile("big", ByteArray(200 * CHUNK_SIZE))))
            assertEquals(ListenerEvent.ReceiveFailed("big", ReceiveFailure.CannotSave), awaitFailure())
        }
        sink.assertNothingLeft()
    }

    // A file that changes, and cancelling

    @Test
    fun aFileThatChangesSizeIsNotSaved() = transferTest {
        withReceiver { address ->
            for (claimedSize in listOf(5L, 500_000L)) {
                val file = MemoryFile("a.txt", ByteArray(100_000), claimedSize)
                assertEquals(SendOutcome.FileUnreadable, send(address, file))
                assertEquals(ListenerEvent.ReceiveFailed("a.txt", ReceiveFailure.Interrupted), awaitFailure())
            }
        }
        sink.assertNothingLeft()
    }

    @Test
    fun aFileThatCannotBeOpenedIsReported() = transferTest {
        withReceiver { assertEquals(SendOutcome.FileUnreadable, send(it, FileSource { throw IOException("Gone") })) }
        assertTrue(offers.isEmpty())
    }

    @Test
    fun cancellingStopsBothSidesAndLeavesNothing() = transferTest {
        withReceiver { address ->
            val endless = EndlessFile()
            tls.sender().send(address, tls.laptop.fingerprint, endless).first {
                it is SendEvent.Sending && it.progress.doneBytes > 0
            }
            assertTrue(endless.isClosed)
            assertEquals(ListenerEvent.ReceiveFailed("endless", ReceiveFailure.Interrupted), awaitFailure())
            // The receiver is free again.
            assertEquals(SendOutcome.Sent("a.txt"), send(address, smallFile()))
        }
        assertEquals(setOf("a.txt"), sink.saved.keys)
    }

    /** The other device stops reading, so our thread is stuck writing. */
    @Test
    fun cancellingWorksWhileTheReceiverIsFrozen() = transferTest {
        val frozen = CompletableDeferred<Unit>()
        tls.withServer(onConnection = {
            it.greetAsServer()
            it.input.readOffer()
            it.output.writeAnswer(Answer.Accepted)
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
            val outcome = tls.sender().send(address, tls.stranger.fingerprint, smallFile()).last()
            val problem = ConnectOutcome.UntrustedPeer(tls.laptop.fingerprint)
            assertEquals(SendEvent.Finished(SendOutcome.NotConnected(problem)), outcome)
        }
        assertTrue(offers.isEmpty())
    }

    // Attacks from a device that is trusted, but sends bad data

    @Test
    fun aDamagedFileIsNotSaved() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                it.output.writeOffer("a.txt", 5)
                assertEquals(Answer.Accepted, it.input.readAnswer())
                it.output.write("hello".encodeToByteArray() + ByteArray(32))
                assertEquals(TransferResult.NotSaved, it.input.readResult())
            }
            assertEquals(ListenerEvent.ReceiveFailed("a.txt", ReceiveFailure.Damaged), awaitFailure())
        }
        sink.assertNothingLeft()
    }

    @Test
    fun aTransferThatStopsEarlyIsNotSaved() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                it.output.writeOffer("a.txt", 5)
                it.input.readAnswer()
                it.output.write("hel".encodeToByteArray())
            }
            assertEquals(ListenerEvent.ReceiveFailed("a.txt", ReceiveFailure.Interrupted), awaitFailure())
        }
        sink.assertNothingLeft()
    }

    @Test
    fun aDangerousNameIsCleanedBeforeTheUserSeesIt() = transferTest {
        withReceiver { address ->
            tls.connect(address).use {
                it.output.writeOffer("../../.ssh/authorized_keys", 0)
                assertEquals(Answer.Accepted, it.input.readAnswer())
                it.output.write(newFileHash().digest())
                assertEquals(TransferResult.Saved, it.input.readResult())
            }
        }
        val cleaned = SafeFileName.from("../../.ssh/authorized_keys")
        assertEquals(cleaned, offers.single().name)
        assertEquals(setOf(cleaned.value), sink.saved.keys)
    }

    @Test
    fun brokenOffersNeverReachTheUser() = transferTest {
        val broken = listOf(
            offerBytes(type = 9),
            offerBytes(size = -1),
            offerBytes(size = Long.MIN_VALUE),
            offerBytes(nameLength = 1025, name = ByteArray(1025) { 'a'.code.toByte() }),
            offerBytes(nameLength = 65535),
            offerBytes(name = byteArrayOf(0xFF.toByte(), 0xFE.toByte())),
        )
        withReceiver { address ->
            broken.forEach { bytes ->
                tls.connect(address).use {
                    it.output.write(bytes)
                    assertTrue(it.isClosedByPeer(), bytes.take(4).toString())
                }
            }
            assertTrue(offers.isEmpty())
            assertEquals(SendOutcome.Sent("a.txt"), send(address, smallFile()))
        }
        assertEquals(1, sink.created)
    }

    // Helpers

    private fun offerBytes(
        type: Int = 1,
        name: ByteArray = "a.txt".encodeToByteArray(),
        nameLength: Int = name.size,
        size: Long = 5,
    ): ByteArray = ByteArrayOutputStream().also {
        DataOutputStream(it).run {
            writeByte(type)
            writeShort(nameLength)
            write(name)
            writeLong(size)
        }
    }.toByteArray()

    private fun SecureConnection.isClosedByPeer() = try {
        input.read() == -1
    } catch (_: IOException) {
        true
    }

    private fun smallFile() = MemoryFile("a.txt", "hello".encodeToByteArray())

    private suspend fun send(address: PeerAddress, file: FileSource): SendOutcome =
        assertIs<SendEvent.Finished>(tls.sender().send(address, tls.laptop.fingerprint, file).last()).outcome

    private fun lastEvent() = generateSequence { events.tryReceive().getOrNull() }.last()

    private suspend fun awaitFailure(): ListenerEvent {
        while (true) events.receive().let { if (it is ListenerEvent.ReceiveFailed) return it }
    }

    private suspend fun withReceiver(
        decisionTimeout: Duration = 10.seconds,
        shouldAccept: suspend (FileOffer) -> Boolean = { true },
        test: suspend (PeerAddress) -> Unit,
    ) {
        val receiver = FileReceiver(sink, { offers += it; shouldAccept(it) }, { events.send(it) }, decisionTimeout)
        tls.withServer(onConnection = { it.greetAsServer(); receiver.receiveFrom(it) }, test = test)
    }

    private fun transferTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withContext(Dispatchers.IO) { withTimeout(20.seconds, block) }
    }

    private class MemoryFile(
        override val name: String,
        content: ByteArray,
        override val size: Long = content.size.toLong(),
    ) : FileSource, OpenFile {
        private val input = content.inputStream()
        override fun open() = this
        override fun read(buffer: ByteArray) = input.read(buffer)
        override fun close() = Unit
    }

    private class EndlessFile : FileSource, OpenFile {
        @Volatile var isClosed = false
        override val name = "endless"
        override val size = Long.MAX_VALUE
        override fun open() = this
        override fun read(buffer: ByteArray) = buffer.size
        override fun close() {
            isClosed = true
        }
    }

    private class MemorySink : FileSink {
        val saved = mutableMapOf<String, ByteArray>()
        private val open = ConcurrentLinkedQueue<IncomingFile>()
        @Volatile var created = 0
        @Volatile var hasSpace = true
        @Volatile var canCreate = true
        @Volatile var failAfterBytes = Int.MAX_VALUE

        fun assertNothingLeft() {
            assertEquals(emptySet(), saved.keys)
            assertTrue(open.isEmpty(), "A partial file was not deleted")
        }

        // The endless file only tests cancelling, so its size does not matter here.
        override fun hasSpaceFor(size: Long) = hasSpace

        override fun create(name: SafeFileName): IncomingFile {
            if (!canCreate) throw IOException("Cannot write here")
            created++
            return object : IncomingFile {
                private val content = ByteArrayOutputStream()
                private var written = 0L
                override fun write(buffer: ByteArray, count: Int) {
                    written += count
                    if (written > failAfterBytes) throw IOException("Disk full")
                    if (name.value != "endless") content.write(buffer, 0, count)
                }
                override fun finish() = name.also { saved[name.value] = content.toByteArray() }
                override fun close() {
                    open.remove(this)
                }
            }.also(open::add)
        }
    }
}
