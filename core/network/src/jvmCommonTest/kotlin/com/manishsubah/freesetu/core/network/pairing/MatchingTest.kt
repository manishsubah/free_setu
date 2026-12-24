package com.manishsubah.freesetu.core.network.pairing

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.MatchingEvent
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.core.domain.OwnDevice
import com.manishsubah.freesetu.core.domain.PairedDevice
import com.manishsubah.freesetu.core.domain.PairingEvent
import com.manishsubah.freesetu.core.domain.PairingOutcome
import com.manishsubah.freesetu.core.domain.PairingToken
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.network.tls.ConnectionResult
import com.manishsubah.freesetu.core.network.tls.DeviceIdentity
import com.manishsubah.freesetu.core.network.tls.SecureConnection
import com.manishsubah.freesetu.core.network.tls.TlsClient
import com.manishsubah.freesetu.core.network.tls.TlsPeerConnector
import com.manishsubah.freesetu.core.network.tls.TlsServer
import com.manishsubah.freesetu.core.network.tls.freeLoopbackPort
import com.manishsubah.freesetu.core.network.tls.greetAsClient
import com.manishsubah.freesetu.core.network.tls.greetAsServer
import com.manishsubah.freesetu.core.network.tls.newTestIdentity
import com.manishsubah.freesetu.core.protocol.MatchConfirmed
import com.manishsubah.freesetu.core.protocol.MatchNumber
import com.manishsubah.freesetu.core.protocol.MatchOffer
import com.manishsubah.freesetu.core.protocol.MatchReveal
import com.manishsubah.freesetu.core.protocol.MatchingNumber
import com.manishsubah.freesetu.core.protocol.PairAccepted
import com.manishsubah.freesetu.core.protocol.PairRefusal
import com.manishsubah.freesetu.core.protocol.PairRefused
import com.manishsubah.freesetu.core.protocol.PairRequest
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val RECEIVING_PORT = 48620
private const val PHONE_PORT = 48777

/** Pairs a phone and a laptop with a 6-digit code, over real TLS on this device. */
class MatchingTest {

    private val laptop = newTestIdentity()
    private val phone = newTestIdentity()
    private val attacker = newTestIdentity()
    private val savedByLaptop = MemoryDevices()
    private val savedByPhone = MemoryDevices()
    private val questionsOnLaptop = ConcurrentLinkedQueue<MatchingQuestion>()
    private val questionsOnPhone = ConcurrentLinkedQueue<MatchingQuestion>()
    private val events = Channel<MatchingEvent>(Channel.UNLIMITED)
    private val announcer = MemoryAnnouncer()
    private var hostKind = DeviceKind.Laptop
    private var guestKind = DeviceKind.Phone

    // Normal use

    @Test
    fun bothDevicesShowTheSameCodeAndRememberEachOther() = matchingTest {
        val outcome = guest().pair(waitForGuest())

        val expectedLaptop = PairedDevice(
            laptop.fingerprint, "Office Mac", DeviceKind.Laptop, PeerAddress("127.0.0.1", RECEIVING_PORT),
        )
        val expectedPhone = PairedDevice(
            phone.fingerprint, "Pixel 10", DeviceKind.Phone, PeerAddress("127.0.0.1", PHONE_PORT),
        )
        assertEquals(PairingOutcome.Paired(expectedLaptop), outcome)
        assertEquals(PairingEvent.Paired(expectedPhone), result())
        assertEquals(listOf(expectedLaptop), savedByPhone.devices.value)
        assertEquals(listOf(expectedPhone), savedByLaptop.devices.value)

        val onLaptop = questionsOnLaptop.single()
        val onPhone = questionsOnPhone.single()
        assertEquals(onLaptop.code.digits, onPhone.code.digits)
        assertEquals("Pixel 10", onLaptop.device.name.value)
        assertEquals("Office Mac", onPhone.device.name.value)
    }

    @Test
    fun anyTwoKindsOfDevicesCanPair() = matchingTest {
        for (host in DeviceKind.entries) for (guest in DeviceKind.entries) {
            hostKind = host
            guestKind = guest
            val outcome = assertIs<PairingOutcome.Paired>(guest().pair(waitForGuest()))
            assertEquals(host, outcome.device.kind)
            assertEquals(guest, assertIs<PairingEvent.Paired>(result()).device.kind)
        }
    }

    @Test
    fun anotherPortIsUsedWhenThePreferredOneIsBusy() = matchingTest {
        ServerSocket(0).use { busy ->
            val address = waitForGuest(port = busy.localPort)
            assertNotEquals(busy.localPort, address.port)
            assertIs<PairingOutcome.Paired>(guest().pair(address))
        }
    }

    @Test
    fun withoutANetworkNobodyCanConnect() = matchingTest {
        launch { host(addresses = emptyList()).waitForGuest(RECEIVING_PORT) { true }.collect(events::send) }.join()
        assertEquals(PairingEvent.NoNetwork, result())
    }

    @Test
    fun thePortClosesWhenNobodyComes() = matchingTest {
        val address = waitForGuest(PairingLimits(codeLifetime = 200.milliseconds))
        assertEquals(PairingEvent.Expired, result())
        assertEquals(PairingOutcome.NotConnected(ConnectOutcome.Unreachable), guest().pair(address))
    }

    @Test
    fun aPhoneThatWasInTimeCanStillFinish() = matchingTest {
        val address = waitForGuest(PairingLimits(codeLifetime = 400.milliseconds)) {
            delay(800)
            true
        }
        assertIs<PairingOutcome.Paired>(guest().pair(address))
        assertIs<PairingEvent.Paired>(result())
    }

    // The list on the phone

    @Test
    fun thePhoneCanFindTheLaptopOnlyWhileItWaits() = matchingTest {
        val address = waitForGuest(PairingLimits(codeLifetime = 1.seconds))
        val service = announcer.started.await()
        assertEquals("_freesetu-pair._tcp", service.type)
        assertEquals(address.port, service.port)
        assertEquals("Office Mac", service.properties["name"])
        assertEquals(listOf(address.host), announcer.addresses)

        assertEquals(PairingEvent.Expired, result())
        announcer.current.first { it == null }
    }

    /** There is only one try, so for all other phones it would fail. */
    @Test
    fun theLaptopLeavesTheListWhenAPhoneHasStarted() = matchingTest {
        val asked = CompletableDeferred<Unit>()
        val address = waitForGuest { asked.complete(Unit); awaitCancellation() }
        announcer.started.await()
        val pairing = launch { guest().pair(address) }
        asked.await()
        announcer.current.first { it == null }
        pairing.cancelAndJoin()
    }

    /** Taking an announcement back can take seconds, and the user should not wait for that. */
    @Test
    fun theResultDoesNotWaitForTheAnnouncer() = matchingTest {
        announcer.goodbye = CompletableDeferred()
        val address = waitForGuest()
        announcer.started.await()
        try {
            assertIs<PairingOutcome.Paired>(guest().pair(address))
            assertIs<PairingEvent.Paired>(result())
        } finally {
            announcer.goodbye.complete(Unit)
        }
    }

    // Both users must agree

    @Test
    fun aNoOnTheLaptopTakesTheQuestionOnThePhoneAway() = matchingTest {
        val takenAway = CompletableDeferred<Unit>()
        val phoneAsked = CompletableDeferred<Unit>()
        val address = waitForGuest { phoneAsked.await(); false }
        val outcome = guest { phoneAsked.complete(Unit); untilCancelled(takenAway) }.pair(address)
        assertEquals(PairingOutcome.Declined, outcome)
        assertEquals(PairingEvent.Declined, result())
        takenAway.await()
        assertNothingSaved()
    }

    @Test
    fun aNoOnThePhoneTakesTheQuestionOnTheLaptopAway() = matchingTest {
        val takenAway = CompletableDeferred<Unit>()
        val laptopAsked = CompletableDeferred<Unit>()
        val address = waitForGuest { laptopAsked.complete(Unit); untilCancelled(takenAway) }
        assertEquals(PairingOutcome.Declined, guest { laptopAsked.await(); false }.pair(address))
        assertEquals(PairingEvent.Declined, result())
        takenAway.await()
        assertNothingSaved()
    }

    @Test
    fun noAnswerCountsAsNo() = matchingTest {
        val address = waitForGuest(PairingLimits(decision = 200.milliseconds)) { awaitCancellation() }
        assertEquals(PairingOutcome.Declined, guest().pair(address))
        assertEquals(PairingEvent.Declined, result())
        assertNothingSaved()
    }

    /** The user of the laptop agreed, but the phone never did. */
    @Test
    fun aYesOnTheLaptopIsNotEnough() = matchingTest {
        val asked = CompletableDeferred<Unit>()
        val address = waitForGuest { asked.complete(Unit); true }
        startExchange(phone, address).use {
            asked.await()
            assertNothingSaved()
        }
        assertEquals(PairingEvent.Failed, result())
        assertNothingSaved()
    }

    /** A laptop that is in a hurry, or an attacker, must not answer in place of the user of the phone. */
    @Test
    fun aLaptopCannotSkipTheQuestionOnThePhone() = matchingTest {
        val takenAway = CompletableDeferred<Unit>()
        val outcome = withFakeLaptop(
            onConnection = {
                it.receivePairingMessage()
                it.send(MatchNumber(number('4'), name("Office Mac"), DeviceKind.Laptop))
                it.receivePairingMessage()
                it.send(PairAccepted(name("Office Mac"), DeviceKind.Laptop, RECEIVING_PORT))
            },
        ) { address -> guest { untilCancelled(takenAway) }.pair(address) }
        assertEquals(PairingOutcome.Failed, outcome)
        assertNothingSaved()
    }

    // Problems while saving

    @Test
    fun thePhoneDoesNotBelieveInAPairingTheLaptopCouldNotSave() = matchingTest {
        savedByLaptop.isBroken = true
        assertEquals(PairingOutcome.Failed, guest().pair(waitForGuest()))
        assertEquals(PairingEvent.Failed, result())
        assertNothingSaved()
    }

    // An attacker between the two devices

    /**
     * The attacker answers the phone as if it were the laptop, and the laptop as if it were the phone. Both
     * connections are encrypted and work. Only the codes show that something is wrong.
     */
    @Test
    fun anAttackerInTheMiddleCausesDifferentCodes() = matchingTest {
        val laptopAddress = waitForGuest { awaitCancellation() }
        val attackerAsLaptop = MemoryDevices()
        val fakeEvents = Channel<MatchingEvent>(Channel.UNLIMITED)
        val fakeLaptop = launch {
            host(identity = attacker, saved = attackerAsLaptop).waitForGuest(RECEIVING_PORT) { true }.collect(fakeEvents::send)
        }
        val fakeAddress = assertIs<MatchingEvent.Ready>(fakeEvents.receive()).addresses.single()
        val codeOnPhone = CompletableDeferred<String>()
        val pairing = launch { guest { codeOnPhone.complete(it.code.digits); awaitCancellation() }.pair(fakeAddress) }
        val fakePhone = launch { guest(attacker) { true }.pair(laptopAddress) }

        codeOnPhone.await()
        while (questionsOnLaptop.isEmpty()) delay(5)
        assertNotEquals(codeOnPhone.await(), questionsOnLaptop.single().code.digits)
        // The question names the real key, not the one that the attacker would like to have.
        assertEquals(attacker.fingerprint, questionsOnLaptop.single().device.key)
        listOf(fakeLaptop, pairing, fakePhone).forEach { it.cancelAndJoin() }
    }

    /** Then the numbers are the same on both sides, and only the keys give the attacker away. */
    @Test
    fun anAttackerWhoForwardsEveryMessageIsNoticed() = matchingTest {
        val laptopAddress = waitForGuest()
        val outcome = withFakeLaptop(
            identity = attacker,
            onConnection = { toPhone ->
                connect(attacker, laptopAddress).use { toLaptop ->
                    toLaptop.send(toPhone.receivePairingMessage())
                    toPhone.send(toLaptop.receivePairingMessage())
                    toLaptop.send(toPhone.receivePairingMessage())
                    assertTrue(toLaptop.isClosedByOtherSide())
                }
            },
        ) { guest().pair(it) }
        assertEquals(PairingOutcome.Failed, outcome)
        assertEquals(PairingEvent.Failed, result())
        assertTrue(questionsOnLaptop.isEmpty())
        assertNothingSaved()
    }

    /** Without this check, an attacker could choose a number that makes the codes match. */
    @Test
    fun aNumberCannotBeChangedAfterSeeingTheOtherOne() = matchingTest {
        val address = waitForGuest()
        connect(attacker, address).use { connection ->
            connection.send(offer(attacker.fingerprint, number('3')))
            assertIs<MatchNumber>(connection.receivePairingMessage())
            connection.send(MatchReveal(number('5')))
            assertTrue(connection.isClosedByOtherSide())
        }
        assertEquals(PairingEvent.Failed, result())
        assertTrue(questionsOnLaptop.isEmpty(), "The user must not see a code from an attacker")
    }

    /** Otherwise it could start again and again, and finish only when the codes match by chance. */
    @Test
    fun anAttackerHasOnlyOneTry() = matchingTest {
        val address = waitForGuest()
        connect(attacker, address).use { first ->
            first.send(offer(attacker.fingerprint, number('3')))
            assertIs<MatchNumber>(first.receivePairingMessage())
            connect(attacker, address).use { second ->
                second.send(offer(attacker.fingerprint, number('5')))
                assertTrue(second.isClosedByOtherSide())
            }
        }
        assertEquals(PairingEvent.Failed, result())
        assertEquals(PairingOutcome.NotConnected(ConnectOutcome.Unreachable), guest().pair(address))
        assertTrue(questionsOnLaptop.isEmpty())
    }

    /** A device that only looks around has not started, so the real phone still has its try. */
    @Test
    fun aConnectionWithoutAnOfferDoesNotUseUpTheTry() = matchingTest {
        val address = waitForGuest()
        connect(attacker, address).close()
        connect(attacker, address).use {
            it.send(PairRequest(PairingToken("0".repeat(32)), name("Pixel 10"), DeviceKind.Phone))
            assertTrue(it.isClosedByOtherSide())
        }
        assertIs<PairingOutcome.Paired>(guest().pair(address))
        assertEquals(phone.fingerprint, savedByLaptop.devices.value.single().key)
    }

    @Test
    fun aDeviceThatStopsInTheMiddleIsDropped() = matchingTest {
        val address = waitForGuest(PairingLimits(request = 300.milliseconds))
        connect(attacker, address).use {
            it.send(offer(attacker.fingerprint, number('3')))
            assertIs<MatchNumber>(it.receivePairingMessage())
            assertEquals(PairingEvent.Failed, result())
        }
    }

    @Test
    fun aMessageOutOfOrderEndsThePairing() = matchingTest {
        val address = waitForGuest()
        connect(attacker, address).use {
            it.send(offer(attacker.fingerprint, number('3')))
            assertIs<MatchNumber>(it.receivePairingMessage())
            it.send(MatchConfirmed)
            assertTrue(it.isClosedByOtherSide())
        }
        assertEquals(PairingEvent.Failed, result())
        assertTrue(questionsOnLaptop.isEmpty())
        assertNothingSaved()
    }

    @Test
    fun aRefusalFromTheLaptopIsReported() = matchingTest {
        val outcome = withFakeLaptop(onConnection = {
            it.receivePairingMessage()
            it.send(PairRefused(PairRefusal.Declined))
        }) { guest().pair(it) }
        assertEquals(PairingOutcome.Failed, outcome)
        assertTrue(questionsOnPhone.isEmpty())
    }

    // Tools

    private fun assertNothingSaved() {
        assertEquals(emptyList(), savedByLaptop.devices.value)
        assertEquals(emptyList(), savedByPhone.devices.value)
    }

    private fun number(digit: Char) = MatchingNumber(digit.toString().repeat(64))

    private fun offer(guest: KeyFingerprint, number: MatchingNumber) =
        MatchOffer(MatchingMath(guest, laptop.fingerprint).commitment(number), name("Pixel 10"), DeviceKind.Phone)

    private suspend fun untilCancelled(cancelled: CompletableDeferred<Unit>): Boolean = try {
        awaitCancellation()
    } finally {
        cancelled.complete(Unit)
    }

    private fun host(
        limits: PairingLimits = PairingLimits(),
        addresses: List<String> = listOf("127.0.0.1"),
        port: Int = freeLoopbackPort(),
        identity: DeviceIdentity = laptop,
        saved: MemoryDevices = savedByLaptop,
    ) = TlsMatchingHost(
        Dispatchers.IO, saved, announcer, { OwnDevice(name("Office Mac"), hostKind) }, port, limits, { addresses },
    ) { identity }

    private lateinit var scope: CoroutineScope

    /** Waits in the background, and returns the address that the laptop shows. */
    private suspend fun waitForGuest(
        limits: PairingLimits = PairingLimits(),
        port: Int = freeLoopbackPort(),
        isSameCode: suspend (MatchingQuestion) -> Boolean = { true },
    ): PeerAddress {
        scope.launch {
            host(limits, port = port).waitForGuest(RECEIVING_PORT) { questionsOnLaptop += it; isSameCode(it) }
                .collect(events::send)
        }
        return assertIs<MatchingEvent.Ready>(events.receive()).addresses.single()
    }

    private suspend fun result() = assertIs<MatchingEvent.Ended>(events.receive()).result

    private inner class Guest(identity: DeviceIdentity, private val isSameCode: suspend (MatchingQuestion) -> Boolean) {
        private val guest = TlsMatchingGuest(
            Dispatchers.IO, TlsPeerConnector(Dispatchers.IO) { identity }, savedByPhone, { PHONE_PORT },
        ) { OwnDevice(name("Pixel 10"), guestKind) }

        suspend fun pair(address: PeerAddress) = guest.pair(address) { questionsOnPhone += it; isSameCode(it) }
    }

    private fun guest(identity: DeviceIdentity = phone, isSameCode: suspend (MatchingQuestion) -> Boolean = { true }) =
        Guest(identity, isSameCode)

    private suspend fun connect(identity: DeviceIdentity, address: PeerAddress): SecureConnection {
        val result = TlsClient(identity, Dispatchers.IO)
            .connect(InetSocketAddress(address.host, address.port), laptop.fingerprint)
        return assertIs<ConnectionResult.Connected>(result).connection.also { it.greetAsClient() }
    }

    /** Behaves like a correct phone until its user would be asked. */
    private suspend fun startExchange(identity: DeviceIdentity, address: PeerAddress): SecureConnection =
        connect(identity, address).also {
            it.send(offer(identity.fingerprint, number('3')))
            assertIs<MatchNumber>(it.receivePairingMessage())
            it.send(MatchReveal(number('3')))
        }

    private suspend fun <T> withFakeLaptop(
        identity: DeviceIdentity = laptop,
        onConnection: suspend (SecureConnection) -> Unit,
        test: suspend (PeerAddress) -> T,
    ): T {
        val server = TlsServer(InetSocketAddress("127.0.0.1", 0), identity, isTrusted = { true }, Dispatchers.IO)
        val serving = scope.async { server.serve { it.greetAsServer(); onConnection(it) } }
        return test(PeerAddress("127.0.0.1", server.port)).also { serving.cancelAndJoin() }
    }

    private fun matchingTest(test: suspend CoroutineScope.() -> Unit): Unit = runBlocking {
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
