package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.ConnectOutcome
import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentLinkedQueue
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
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** IPv4 on purpose: Android's default loopback address is IPv6. */
private val LOOPBACK = InetAddress.getByName("127.0.0.1")

class TlsConnectionTest {

    private val laptop = newTestIdentity()
    private val phone = newTestIdentity()
    private val stranger = newTestIdentity()
    private val refusedKeys = ConcurrentLinkedQueue<KeyFingerprint>()

    // Normal use

    @Test
    fun pairedDevicesExchangeDataAndKnowEachOther() = socketTest {
        val peerSeenByServer = CompletableDeferred<KeyFingerprint>()
        withServer(onConnection = {
            peerSeenByServer.complete(it.peer)
            it.output.write(it.input.readExactly(5).reversedArray())
        }) { address ->
            connectAs(phone, address).use { connection ->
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
        assertEquals(listOf(stranger.fingerprint), refusedKeys.toList())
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
        onRefused = refusedKeys::add,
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
