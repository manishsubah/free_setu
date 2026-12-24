package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.FileOffer
import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingInvitation
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingRequest
import com.manishsubah.freesetu.core.domain.PairingToken
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.SafeFileName
import com.manishsubah.freesetu.core.network.tls.ConnectionResult
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsClient
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.freeLoopbackPort
import com.manishsubah.freesetu.core.network.tls.greetAsClient
import com.manishsubah.freesetu.core.network.tls.newTestIdentity
import com.manishsubah.freesetu.core.protocol.Commitment
import com.manishsubah.freesetu.core.protocol.FrameHeader
import com.manishsubah.freesetu.core.protocol.MatchOffer
import com.manishsubah.freesetu.core.protocol.MessageCodec
import com.manishsubah.freesetu.core.protocol.Offer
import com.manishsubah.freesetu.core.protocol.PairRequest
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val RECEIVING_PORT = 48620
private const val PHONE_PORT = 48777

/** Pairs a phone and a laptop over real TLS on this device. */
class PairingTest {

    private val laptop = newTestIdentity()
    private val phone = newTestIdentity()
    private val stranger = newTestIdentity()
    private val savedByLaptop = MemoryDevices()
    private val savedByPhone = MemoryDevices()
    private val questions = ConcurrentLinkedQueue<PairingRequest>()
    private val events = Channel<PairingEvent>(Channel.UNLIMITED)
    private var hostKind = DeviceKind.Laptop
    private var guestKind = DeviceKind.Phone

    // Normal use

    @Test
    fun bothDevicesRememberEachOther() = pairingTest {
        val invitation = invite()
        val outcome = guest().pair(invitation)

        val expectedLaptop = PairedDevice(
            laptop.fingerprint, "Office Mac", DeviceKind.Laptop, PeerAddress("127.0.0.1", RECEIVING_PORT),
        )
        val expectedPhone = PairedDevice(
            phone.fingerprint, "Pixel 10", DeviceKind.Phone, PeerAddress("127.0.0.1", PHONE_PORT),
        )
        assertEquals(PairingOutcome.Paired(expectedLaptop), outcome)
        assertEquals(PairingEvent.Paired(expectedPhone), events.receive())
        assertEquals(listOf(expectedLaptop), savedByPhone.devices.value)
        assertEquals(listOf(expectedPhone), savedByLaptop.devices.value)
        assertEquals("Pixel 10", questions.single().name.value)
    }

    @Test
    fun anyTwoKindsOfDevicesCanPair() = pairingTest {
        for (host in DeviceKind.entries) for (guest in DeviceKind.entries) {
            hostKind = host
            guestKind = guest
            val outcome = assertIs<PairingOutcome.Paired>(guest().pair(invite()))
            assertEquals(host, outcome.device.kind)
            assertEquals(guest, assertIs<PairingEvent.Paired>(events.receive()).device.kind)
        }
    }

    /** It can still send, and the laptop can find it by searching later. */
    @Test
    fun aPhoneThatCannotReceiveIsSavedWithoutAnAddress() = pairingTest {
        assertIs<PairingOutcome.Paired>(guest(port = null).pair(invite()))
        assertNull(savedByLaptop.devices.value.single().address)
    }

    @Test
    fun nothingIsSavedWhenTheUserDeclines() = pairingTest {
        assertEquals(PairingOutcome.Declined, guest().pair(invite { false }))
        assertEquals(PairingEvent.Declined, events.receive())
        assertNothingSaved()
    }

    @Test
    fun noAnswerCountsAsNo() = pairingTest {
        val invitation = invite(PairingLimits(decision = 200.milliseconds)) { awaitCancellation() }
        assertEquals(PairingOutcome.Declined, guest().pair(invitation))
        assertEquals(PairingEvent.Declined, events.receive())
        assertNothingSaved()
    }

    @Test
    fun addressesThatDoNotAnswerAreSkipped() = pairingTest {
        val invitation = invite()
        val closed = PeerAddress("127.0.0.1", 1)
        assertIs<PairingOutcome.Paired>(guest().pair(invitation.copy(addresses = listOf(closed) + invitation.addresses)))
    }

    @Test
    fun withoutANetworkThereIsNoCode() = pairingTest {
        launch { host(addresses = emptyList()).invite(RECEIVING_PORT) { true }.collect(events::send) }.join()
        assertEquals(PairingEvent.NoNetwork, events.receive())
        assertTrue(events.tryReceive().isFailure)
    }

    // Problems while saving

    @Test
    fun thePhoneDoesNotBelieveInAPairingTheLaptopCouldNotSave() = pairingTest {
        savedByLaptop.isBroken = true
        assertEquals(PairingOutcome.Failed, guest().pair(invite()))
        assertEquals(PairingEvent.Failed, events.receive())
        assertNothingSaved()
    }

    @Test
    fun aPhoneThatCannotSaveReportsIt() = pairingTest {
        savedByPhone.isBroken = true
        assertEquals(PairingOutcome.Failed, guest().pair(invite()))
    }

    // Attacks

    @Test
    fun aWrongSecretIsRefusedAndDoesNotDisturbTheRealPhone() = pairingTest {
        val invitation = invite()
        val guess = invitation.copy(token = PairingToken("0".repeat(32)))
        repeat(20) { assertEquals(PairingOutcome.CodeNotValid, guest(stranger).pair(guess)) }
        assertTrue(questions.isEmpty(), "The user must not be asked about a stranger")

        assertIs<PairingOutcome.Paired>(guest().pair(invitation))
        assertEquals(listOf(phone.fingerprint), savedByLaptop.devices.value.map { it.key })
    }

    @Test
    fun aSecretWorksOnlyOnce() = pairingTest {
        val decision = CompletableDeferred<Boolean>()
        val invitation = invite { decision.await() }
        val first = async { guest().pair(invitation) }
        while (questions.isEmpty()) delay(5)
        assertEquals(PairingOutcome.CodeNotValid, guest(stranger).pair(invitation))

        decision.complete(true)
        assertIs<PairingOutcome.Paired>(first.await())
        assertEquals(phone.fingerprint, questions.single().key)
        assertIs<PairingEvent.Paired>(events.receive())
        // The port is closed now, so the same code leads nowhere.
        assertEquals(PairingOutcome.NotConnected(ConnectOutcome.Unreachable), guest(stranger).pair(invitation))
    }

    @Test
    fun onlyOneOfManyDevicesAtTheSameMomentGetsIn() = pairingTest {
        val decision = CompletableDeferred<Boolean>()
        val invitation = invite { decision.await() }
        val others = List(8) { async { guest(newTestIdentity()).pair(invitation) } }
        while (others.count { it.isCompleted } < 7) delay(5)
        decision.complete(true)
        val outcomes = others.awaitAll()
        assertEquals(1, outcomes.count { it is PairingOutcome.Paired })
        assertEquals(7, outcomes.count { it == PairingOutcome.CodeNotValid })
        assertEquals(1, questions.size)
        assertEquals(1, savedByLaptop.devices.value.size)
    }

    @Test
    fun anOldSecretIsUselessAndThePortCloses() = pairingTest {
        val invitation = invite(PairingLimits(codeLifetime = 300.milliseconds))
        assertEquals(PairingEvent.Expired, events.receive())
        assertEquals(PairingOutcome.NotConnected(ConnectOutcome.Unreachable), guest().pair(invitation))
        assertNothingSaved()
    }

    @Test
    fun aPhoneThatWasInTimeCanStillFinish() = pairingTest {
        val invitation = invite(PairingLimits(codeLifetime = 400.milliseconds)) {
            delay(800)
            true
        }
        assertIs<PairingOutcome.Paired>(guest().pair(invitation))
        assertIs<PairingEvent.Paired>(events.receive())
    }

    /** A fake laptop at the same address must not learn the secret. */
    @Test
    fun theSecretIsNeverSentToAnotherLaptop() = pairingTest {
        val invitation = invite().copy(key = stranger.fingerprint)
        val outcome = guest().pair(invitation)
        assertEquals(PairingOutcome.NotConnected(ConnectOutcome.UntrustedPeer(laptop.fingerprint)), outcome)
        // The real secret was in that invitation. If it had been sent, the user would have been asked.
        assertTrue(questions.isEmpty())
        assertNothingSaved()
    }

    @Test
    fun aFileCannotBeSentToThePairingPort() = pairingTest {
        val invitation = invite()
        val offer = MessageCodec.encode(Offer(listOf(FileOffer(SafeFileName.from("virus.exe"), 5))))
        val data = FrameHeader.forFileData(5).toBytes() + ByteArray(5)
        for (bytes in listOf(offer, data, offer + data)) {
            connect(stranger, invitation).use { connection ->
                connection.output.write(bytes)
                assertTrue(connection.isClosedByOtherSide())
            }
        }
        assertTrue(questions.isEmpty())
        assertIs<PairingOutcome.Paired>(guest().pair(invitation))
    }

    /** Whoever scans must know the secret. The other way to pair needs no secret, so it must not work here. */
    @Test
    fun theSecretCannotBeAvoidedWithAMatchingCode() = pairingTest {
        val invitation = invite()
        connect(stranger, invitation).use { connection ->
            connection.send(MatchOffer(Commitment("a".repeat(64)), name("Pixel 10"), DeviceKind.Phone))
            assertTrue(connection.isClosedByOtherSide())
        }
        assertTrue(questions.isEmpty())
        assertIs<PairingOutcome.Paired>(guest().pair(invitation))
    }

    /** Pairing is one question. The same connection cannot be used for anything after it. */
    @Test
    fun theConnectionEndsAfterTheAnswer() = pairingTest {
        val invitation = invite { false }
        connect(phone, invitation).use { connection ->
            connection.send(PairRequest(invitation.token, name("Pixel 10"), DeviceKind.Phone))
            connection.receivePairingMessage()
            assertTrue(connection.isClosedByOtherSide())
        }
    }

    @Test
    fun aDeviceThatIsTooSlowIsDropped() = pairingTest {
        val invitation = invite(PairingLimits(request = 300.milliseconds))
        // A correct start of a long request. Each byte comes in time, but the whole request never does.
        val start = byteArrayOf(10, 0, 0, 16, 0)
        connect(stranger, invitation).use { connection ->
            connection.output.write(start)
            val dropped = async {
                try {
                    repeat(100) {
                        connection.output.write(' '.code)
                        Thread.sleep(50)
                    }
                    false
                } catch (_: IOException) {
                    true
                }
            }
            assertTrue(dropped.await())
        }
        assertIs<PairingOutcome.Paired>(guest().pair(invitation))
    }

    @Test
    fun closingTheScreenClosesThePort() = pairingTest {
        val collecting = launch { host().invite(RECEIVING_PORT) { true }.collect(events::send) }
        val invitation = assertIs<PairingEvent.Ready>(events.receive()).invitation
        collecting.cancelAndJoin()
        assertEquals(PairingOutcome.NotConnected(ConnectOutcome.Unreachable), guest().pair(invitation))
    }

    @Test
    fun everyInvitationHasANewSecret() = pairingTest {
        val first = invite()
        val second = invite()
        assertNotEquals(first.token, second.token)
    }

    private fun assertNothingSaved() {
        assertEquals(emptyList(), savedByLaptop.devices.value)
        assertEquals(emptyList(), savedByPhone.devices.value)
    }

    private fun host(limits: PairingLimits = PairingLimits(), addresses: List<String> = listOf("127.0.0.1")) =
        TlsPairingHost(
            Dispatchers.IO, savedByLaptop, { OwnDevice(name("Office Mac"), hostKind) }, freeLoopbackPort(), limits,
            { addresses },
        ) { laptop }

    private fun guest(identity: DeviceIdentity = phone, port: Int? = PHONE_PORT) = TlsPairingGuest(
        TlsPeerConnector(Dispatchers.IO) { identity }, savedByPhone, { port },
    ) { OwnDevice(name("Pixel 10"), guestKind) }

    private suspend fun connect(identity: DeviceIdentity, invitation: PairingInvitation): SecureConnection {
        val address = invitation.addresses.first()
        val result = TlsClient(identity, Dispatchers.IO)
            .connect(InetSocketAddress(address.host, address.port), invitation.key)
        return assertIs<ConnectionResult.Connected>(result).connection.also { it.greetAsClient() }
    }

    private lateinit var scope: CoroutineScope

    /** Opens an invitation in the background, and returns what the QR code would show. */
    private suspend fun invite(
        limits: PairingLimits = PairingLimits(),
        shouldPair: suspend (PairingRequest) -> Boolean = { true },
    ): PairingInvitation {
        scope.launch {
            host(limits).invite(RECEIVING_PORT) { questions += it; shouldPair(it) }.collect(events::send)
        }
        return assertIs<PairingEvent.Ready>(events.receive()).invitation
    }

    private fun pairingTest(test: suspend CoroutineScope.() -> Unit): Unit = runBlocking {
        withContext(Dispatchers.IO) {
            withTimeout(20.seconds) {
                val hosts = Job(coroutineContext[Job])
                scope = CoroutineScope(coroutineContext + hosts)
                test()
                hosts.cancelAndJoin()
            }
        }
    }
}
