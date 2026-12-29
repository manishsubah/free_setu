package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** IPv4 on purpose: Android's default loopback address is IPv6. */
private val LOOPBACK = InetAddress.getByName("127.0.0.1")

class TlsConnectionTest {

    private val laptop = newTestIdentity()
    private val phone = newTestIdentity()
    private val stranger = newTestIdentity()

    // Normal use

    @Test
    fun pairedDevicesExchangeDataAndKnowEachOther() = socketTest {
        val peerSeenByServer = CompletableDeferred<KeyFingerprint>()
        withServer(onConnection = {
            assertEquals("TLSv1.3", it.negotiatedProtocol)
            peerSeenByServer.complete(it.peer)
            it.output.write(it.input.readExactly(5).reversedArray())
        }) { address ->
            connectAs(phone, address).use { connection ->
                assertEquals("TLSv1.3", connection.negotiatedProtocol)
                connection.output.write("hello".encodeToByteArray())
                assertEquals("olleh", connection.input.readExactly(5).decodeToString())
                assertEquals(laptop.fingerprint, connection.peer)
            }
            assertEquals(phone.fingerprint, peerSeenByServer.await())
        }
    }

    @Test
    fun largeDataArrivesUnchanged() = socketTest {
        val chunk = Random(seed = 1).nextBytes(64 * 1024)
        val chunkCount = 800
        val received = CompletableDeferred<ByteArray>()
        withServer(onConnection = { connection ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = connection.input.read(buffer)
                if (count == -1) break
                digest.update(buffer, 0, count)
            }
            received.complete(digest.digest())
        }) { address ->
            val sent = MessageDigest.getInstance("SHA-256")
            connectAs(phone, address).use { connection ->
                repeat(chunkCount) {
                    connection.output.write(chunk)
                    sent.update(chunk)
                }
            }
            assertContentEquals(sent.digest(), received.await())
        }
    }

    // Attacks

    @Test
    fun clientRefusesAServerWithTheWrongKey() = socketTest {
        val connections = AtomicInteger()
        withServer(identity = stranger, onConnection = { connections.incrementAndGet() }) { address ->
            val result = client(phone).connect(address, laptop.fingerprint)
            assertEquals(stranger.fingerprint, assertIs<ConnectionResult.UntrustedPeer>(result).key)
        }
        assertEquals(0, connections.get())
    }

    @Test
    fun connectingWithoutAKnownKeyOnlyRevealsTheKey() = socketTest {
        val connections = AtomicInteger()
        withServer(onConnection = { connections.incrementAndGet() }) { address ->
            val result = client(phone).connect(address, trustedPeer = null)
            assertEquals(laptop.fingerprint, assertIs<ConnectionResult.UntrustedPeer>(result).key)
        }
        assertEquals(0, connections.get())
    }

    /** Attack: somebody made this device save, scan or type an address on the internet. */
    @Test
    fun nothingConnectsOutsideTheLocalNetwork() = socketTest {
        // Every connection needs the identity, so this fails when one is even tried.
        val connector = TlsPeerConnector(Dispatchers.IO) { error("A connection was tried") }
        for (host in listOf("8.8.8.8", "172.32.0.1", "192.169.0.1", "0.0.0.0", "10.example.com", "::ffff:8.8.8.8")) {
            assertEquals(ConnectOutcome.Unreachable, connector.connect(PeerAddress(host, 48620), laptop.fingerprint), host)
        }
    }

    /** Attack: the port of this device can be reached from the internet. */
    @Test
    fun serverShowsNothingToADeviceOutsideTheLocalNetwork() = socketTest {
        val connections = AtomicInteger()
        val server = TlsServer(
            InetSocketAddress(LOOPBACK, 0), laptop, { it == phone.fingerprint }, Dispatchers.IO, isAllowed = { false },
        )
        server.use {
            val serving = launch { server.serve { connections.incrementAndGet() } }
            // UntrustedPeer would mean that the certificate was visible.
            val result = client(phone).connect(InetSocketAddress(LOOPBACK, server.port), trustedPeer = null)
            assertFalse(result is ConnectionResult.UntrustedPeer || result is ConnectionResult.Connected, "$result")
            server.close()
            serving.join()
        }
        assertEquals(0, connections.get())
    }

    @Test
    fun onlyLocalIpv4DevicesMayConnect() {
        fun isAllowed(address: String) = isOnLocalNetwork(InetAddress.getByName(address))
        listOf("192.168.1.5", "10.0.0.7", "172.20.10.2", "127.0.0.1", "::ffff:192.168.1.5").forEach { assertTrue(isAllowed(it), it) }
        listOf("8.8.8.8", "172.32.0.1", "192.169.0.1", "2001:4860:4860::8888", "fe80::1", "fd00::1", "::ffff:8.8.8.8")
            .forEach { assertFalse(isAllowed(it), it) }
    }

    @Test
    fun serverRefusesAnUnknownClient() = socketTest {
        val connections = AtomicInteger()
        withServer(onConnection = { connections.incrementAndGet() }) { address ->
            val result = client(stranger).connect(address, laptop.fingerprint)
            if (result is ConnectionResult.Connected) {
                result.connection.use { assertFailsWith<IOException> { it.input.read() } }
            }
        }
        assertEquals(0, connections.get())
    }

    @Test
    fun serverRefusesAClientWithoutACertificate() = socketTest {
        val connections = AtomicInteger()
        withServer(onConnection = { connections.incrementAndGet() }) { address ->
            assertFailsWith<IOException> { readAsUnsafeClient(address, "TLSv1.3") }
        }
        assertEquals(0, connections.get())
    }

    @Test
    fun copyingACertificateWithoutItsPrivateKeyDoesNotWork() = socketTest {
        val connections = AtomicInteger()
        val fakeLaptop = DeviceIdentity(stranger.privateKey, laptop.certificate)
        withServer(identity = fakeLaptop, onConnection = { connections.incrementAndGet() }) { address ->
            assertIs<ConnectionResult.HandshakeFailed>(client(phone).connect(address, laptop.fingerprint))
        }
        assertEquals(0, connections.get())
    }

    @Test
    fun serverRefusesOlderTls() = socketTest {
        val connections = AtomicInteger()
        withServer(onConnection = { connections.incrementAndGet() }) { address ->
            assertFailsWith<IOException> {
                readAsUnsafeClient(address, "TLSv1.2", DeviceKeyManager(phone))
            }
        }
        assertEquals(0, connections.get())
    }

    @Test
    fun aSilentStrangerDoesNotBlockAPairedDevice() = socketTest {
        withServer(onConnection = { it.output.write(1) }) { address ->
            Socket(address.address, address.port).use {
                withTimeout(5.seconds) {
                    connectAs(phone, address).use { assertEquals(1, it.input.read()) }
                }
            }
        }
    }

    // Failure and cancellation

    /** The server may hang up during or after the client's last handshake message, so try many times. */
    @Test
    fun aRefusalIsNeverReportedAsUnreachable() = socketTest {
        withServer(onConnection = {}) { address ->
            val connector = TlsPeerConnector(Dispatchers.IO) { stranger }
            repeat(50) {
                val outcome = connector.connect(PeerAddress("127.0.0.1", address.port), laptop.fingerprint)
                assertEquals(ConnectOutcome.NotAcceptedByPeer, outcome)
            }
        }
    }

    @Test
    fun serverKeepsWorkingAfterAConnectionIsLost() = socketTest {
        val connections = AtomicInteger()
        withServer(onConnection = {
            if (connections.incrementAndGet() == 1) throw IOException("lost")
            it.output.write(1)
        }) { address ->
            connectAs(phone, address).close()
            while (connections.get() == 0) delay(10.milliseconds)
            connectAs(phone, address).use { assertEquals(1, it.input.read()) }
        }
    }

    @Test
    fun connectingToAClosedPortIsUnreachable() = socketTest {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val address = InetSocketAddress(LOOPBACK, unusedPort)
        assertIs<ConnectionResult.Unreachable>(client(phone).connect(address, laptop.fingerprint))
    }

    @Test
    fun connectingToAServerThatNeverAnswersTimesOut() = socketTest {
        silentServer { address ->
            val client = TlsClient(phone, Dispatchers.IO, timeout = 300.milliseconds)
            assertIs<ConnectionResult.Unreachable>(client.connect(address, laptop.fingerprint))
        }
    }

    @Test
    fun cancellingAConnectionAttemptStopsItAtOnce() = socketTest {
        silentServer { address ->
            val attempt = async { client(phone).connect(address, laptop.fingerprint) }
            delay(200.milliseconds)
            withTimeout(2.seconds) { attempt.cancelAndJoin() }
            assertTrue(attempt.isCancelled)
        }
    }

    @Test
    fun cancellingTheServerClosesItsPortAndConnections() = socketTest {
        val server = newServer(laptop)
        val isReading = CompletableDeferred<Unit>()
        val serving: Job = launch {
            server.serve {
                isReading.complete(Unit)
                it.input.read()
            }
        }
        val address = InetSocketAddress(LOOPBACK, server.port)
        connectAs(phone, address).use {
            isReading.await()
            withTimeout(2.seconds) { serving.cancelAndJoin() }
            assertIs<ConnectionResult.Unreachable>(client(phone).connect(address, laptop.fingerprint))
        }
    }

    // Helpers

    /** Uses real time, because virtual test time does not work with real sockets. */
    private fun socketTest(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        withContext(Dispatchers.IO) { withTimeout(20.seconds, block) }
    }

    private fun InputStream.readExactly(count: Int) = ByteArray(count).also { DataInputStream(this).readFully(it) }

    private fun client(identity: DeviceIdentity) = TlsClient(identity, Dispatchers.IO)

    private suspend fun connectAs(identity: DeviceIdentity, address: InetSocketAddress): SecureConnection =
        assertIs<ConnectionResult.Connected>(client(identity).connect(address, laptop.fingerprint)).connection

    private fun newServer(identity: DeviceIdentity) = TlsServer(
        address = InetSocketAddress(LOOPBACK, 0),
        identity = identity,
        isTrusted = { it == phone.fingerprint },
        ioDispatcher = Dispatchers.IO,
    )

    private suspend fun CoroutineScope.withServer(
        identity: DeviceIdentity = laptop,
        onConnection: suspend (SecureConnection) -> Unit,
        test: suspend (InetSocketAddress) -> Unit,
    ) {
        newServer(identity).use { server ->
            val serving = launch { server.serve(onConnection) }
            test(InetSocketAddress(LOOPBACK, server.port))
            server.close()
            serving.join()
        }
    }

    private suspend fun silentServer(test: suspend (InetSocketAddress) -> Unit) {
        ServerSocket(0, 1, LOOPBACK).use {
            test(InetSocketAddress(it.inetAddress, it.localPort))
        }
    }

    /** Plays an attacker's client, which accepts any server and can use older TLS. */
    private fun readAsUnsafeClient(address: InetSocketAddress, protocol: String, vararg keys: KeyManager): Int {
        val acceptAnyone = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val context = SSLContext.getInstance(protocol).apply { init(keys, arrayOf(acceptAnyone), null) }
        return (context.socketFactory.createSocket(address.address, address.port) as SSLSocket).use {
            it.enabledProtocols = arrayOf(protocol)
            it.startHandshake()
            it.inputStream.read()
        }
    }
}
