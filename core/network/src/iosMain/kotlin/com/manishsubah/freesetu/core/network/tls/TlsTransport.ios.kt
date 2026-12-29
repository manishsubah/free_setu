@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.domain.PeerAddress
import com.manishsubah.freesetu.core.domain.FileIOException
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.cinterop.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreFoundation.CFRelease
import platform.Network.*
import platform.Security.*
import platform.darwin.*
import platform.posix.*

private const val MAX_CONNECTIONS = 16
private val HANDSHAKE_TIMEOUT = 10.seconds
private val CLOSE_TIMEOUT = 500.milliseconds
private val callbackQueue = dispatch_queue_create("com.manishsubah.freesetu.tls", null)

actual abstract class WireInput {
    actual abstract fun read(): Int
    actual open fun read(buffer: ByteArray): Int = read(buffer, 0, buffer.size)
    actual open fun read(buffer: ByteArray, offset: Int, length: Int): Int = error("Missing reader")
}

actual abstract class WireOutput {
    actual abstract fun write(value: Int)
    actual open fun write(buffer: ByteArray) = write(buffer, 0, buffer.size)
    actual open fun write(buffer: ByteArray, offset: Int, length: Int): Unit = error("Missing writer")
}

actual class SecureConnection internal constructor(
    private val connection: nw_connection_t,
    actual val peer: KeyFingerprint,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val dataContext = checkNotNull(nw_content_context_create("freesetu-data"))
    @Volatile private var idleTimeout = IDLE_TIMEOUT
    @Volatile internal actual var beforeAbort: () -> Unit = {}

    internal actual val peerHost: String? get() = connection.remoteHost()

    actual val input: WireInput = object : WireInput() {
        override fun read(): Int {
            val byte = ByteArray(1)
            return if (read(byte, 0, 1) == -1) -1 else byte[0].toUByte().toInt()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            val result = SocketCallback<dispatch_data_t?>()
            nw_connection_receive(connection, 1u, length.toUInt()) { data, _, _, error ->
                result.complete(data, error)
            }
            val data = result.waitFor(idleTimeout) ?: return -1
            val count = dispatch_data_get_size(data).toInt()
            if (count == 0) return -1
            if (count > length) throw FileIOException("Received more data than requested")
            buffer.usePinned { pinned ->
                dispatch_data_apply(data) { _, relative, bytes, size ->
                    memcpy(pinned.addressOf(offset + relative.toInt()), bytes, size)
                    true
                }
            }
            return count
        }
    }

    actual val output: WireOutput = object : WireOutput() {
        override fun write(value: Int) = write(byteArrayOf(value.toByte()))

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            if (length == 0) return
            // A null destructor asks dispatch to copy the data before the Kotlin buffer is unpinned.
            val data = buffer.usePinned {
                checkNotNull(dispatch_data_create(it.addressOf(offset), length.toULong(), null, null))
            }
            val result = SocketCallback<Unit>()
            nw_connection_send(connection, data, dataContext, true) { error ->
                result.complete(Unit, error)
            }
            result.waitFor(idleTimeout.takeUnless { it == Duration.ZERO } ?: IDLE_TIMEOUT)
        }
    }

    internal actual fun setIdleTimeout(timeout: Duration) {
        idleTimeout = timeout
    }

    internal actual fun abort() {
        if (closed.compareAndSet(false, true)) {
            try {
                beforeAbort()
            } finally {
                nw_connection_force_cancel(connection)
            }
        }
    }

    actual override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            val result = SocketCallback<Unit>()
            val context = checkNotNull(nw_content_context_create("freesetu-close"))
            nw_content_context_set_is_final(context, true)
            nw_connection_send(connection, null, context, true) { error ->
                result.complete(Unit, error)
            }
            result.waitFor(CLOSE_TIMEOUT)
        } catch (_: FileIOException) {
            // The peer already closed or stopped reading.
        } finally {
            nw_connection_cancel(connection)
        }
    }
}

/** The IPv4 address of the other device, or null when it uses IPv6. */
private fun nw_connection_t.remoteHost(): String? {
    val address = nw_endpoint_copy_address_string(nw_connection_copy_endpoint(this)) ?: return null
    return try {
        // Apple can add the network interface, as in "192.168.1.5%en0".
        address.toKString().removePrefix("::ffff:").substringBefore('%').takeIf { PeerAddress.parse(it) != null }
    } finally {
        free(address)
    }
}

private class SocketCallback<T> {
    private val signal = dispatch_semaphore_create(0)
    private var outcome: Result<T>? = null

    fun complete(value: T, error: nw_error_t?) {
        outcome = if (error == null) Result.success(value)
        else Result.failure(FileIOException("Connection closed"))
        dispatch_semaphore_signal(signal)
    }

    fun waitFor(timeout: Duration): T {
        // The sender reads for a cancel or confirmation even when the receiver is silent during a large write.
        val deadline = if (timeout == Duration.ZERO) DISPATCH_TIME_FOREVER
        else dispatch_time(DISPATCH_TIME_NOW, timeout.inWholeNanoseconds)
        val status = dispatch_semaphore_wait(signal, deadline)
        if (status != 0L) throw FileIOException("Connection timed out")
        return checkNotNull(outcome).getOrThrow()
    }
}

private fun parameters(identity: DeviceIdentity, verify: (KeyFingerprint) -> Boolean): nw_parameters_t =
    checkNotNull(nw_parameters_create_secure_tcp({ options ->
        val tls = nw_tls_copy_sec_protocol_options(options)
        sec_protocol_options_set_local_identity(tls, identity.identity)
        sec_protocol_options_set_min_tls_protocol_version(tls, tls_protocol_version_TLSv13)
        sec_protocol_options_set_max_tls_protocol_version(tls, tls_protocol_version_TLSv13)
        sec_protocol_options_set_peer_authentication_required(tls, true)
        sec_protocol_options_set_tls_resumption_enabled(tls, false)
        sec_protocol_options_set_tls_tickets_enabled(tls, false)
        sec_protocol_options_set_verify_block(tls, { metadata, _, reply ->
            val key = metadata.fingerprint()
            reply?.invoke(key != null && verify(key))
        }, callbackQueue)
    }, NW_PARAMETERS_DEFAULT_CONFIGURATION)).also {
        // Files never use mobile data.
        nw_parameters_prohibit_interface_type(it, nw_interface_type_cellular)
    }

private fun sec_protocol_metadata_t?.fingerprint(): KeyFingerprint? {
    if (this == null) return null
    var first = true
    var fingerprint: KeyFingerprint? = null
    sec_protocol_metadata_access_peer_certificate_chain(this) { certificate ->
        if (first) {
            first = false
            sec_certificate_copy_ref(certificate)?.let {
                try {
                    fingerprint = peerFingerprint(it)
                } finally {
                    CFRelease(it)
                }
            }
        }
    }
    return fingerprint
}

private suspend fun nw_connection_t.startAndAuthenticate(timeout: Duration): KeyFingerprint? {
    val result = CompletableDeferred<KeyFingerprint?>()
    nw_connection_set_queue(this, callbackQueue)
    nw_connection_set_state_changed_handler(this) { state, _ ->
        when (state) {
            nw_connection_state_ready -> {
                val metadata = nw_connection_copy_protocol_metadata(this, nw_protocol_copy_tls_definition())
                result.complete(nw_tls_copy_sec_protocol_metadata(metadata).fingerprint())
            }
            nw_connection_state_waiting, nw_connection_state_failed, nw_connection_state_cancelled -> result.complete(null)
        }
    }
    nw_connection_start(this)
    return try {
        withTimeoutOrNull(timeout) { result.await() }
    } finally {
        nw_connection_set_state_changed_handler(this, null)
    }
}

internal actual suspend fun connectTls(
    address: PeerAddress,
    identity: DeviceIdentity,
    trustedPeer: KeyFingerprint?,
    dispatcher: CoroutineDispatcher,
    timeout: Duration,
): ConnectionResult {
    val seen = AtomicReference<KeyFingerprint?>(null)
    val endpoint = nw_endpoint_create_host(address.host, address.port.toString())
    val network = parameters(identity) { peer ->
        seen.store(peer)
        peer == trustedPeer
    }
    val connection = nw_connection_create(endpoint, network) ?: return ConnectionResult.Unreachable
    var succeeded = false
    try {
        val peer = connection.startAndAuthenticate(timeout)
        if (peer != null && peer == trustedPeer) {
            succeeded = true
            return ConnectionResult.Connected(SecureConnection(connection, peer))
        }
        val presented = seen.load()
        return when {
            presented == null -> ConnectionResult.Unreachable
            presented != trustedPeer -> ConnectionResult.UntrustedPeer(presented)
            else -> ConnectionResult.ClosedByPeer
        }
    } finally {
        if (!succeeded) nw_connection_cancel(connection)
    }
}

internal actual fun listenTls(
    port: Int,
    identity: DeviceIdentity,
    isTrusted: (KeyFingerprint) -> Boolean,
    dispatcher: CoroutineDispatcher,
): ListeningServer = try {
    AppleListener(port, parameters(identity, isTrusted), dispatcher)
} catch (_: PortInUse) {
    AppleListener(0, parameters(identity, isTrusted), dispatcher)
}

private class PortInUse : FileIOException("Local port is in use")

private class AppleListener(
    requestedPort: Int,
    parameters: nw_parameters_t,
    private val dispatcher: CoroutineDispatcher,
) : ListeningServer {
    private val listener = checkNotNull(if (requestedPort == 0) nw_listener_create(parameters)
        else nw_listener_create_with_port(requestedPort.toString(), parameters))
    private val connections = Channel<nw_connection_t>(MAX_CONNECTIONS, onUndeliveredElement = ::nw_connection_cancel)
    override val port: Int

    init {
        val ready = dispatch_semaphore_create(0)
        var problem: FileIOException? = null
        nw_listener_set_queue(listener, callbackQueue)
        nw_listener_set_state_changed_handler(listener) { state, error ->
            when (state) {
                nw_listener_state_ready -> dispatch_semaphore_signal(ready)
                nw_listener_state_failed, nw_listener_state_cancelled -> {
                    problem = if (error != null && nw_error_get_error_domain(error) == nw_error_domain_posix &&
                        nw_error_get_error_code(error) == EADDRINUSE
                    ) PortInUse() else FileIOException("Could not listen on the local network")
                    connections.close(problem)
                    dispatch_semaphore_signal(ready)
                }
            }
        }
        nw_listener_set_new_connection_handler(listener) { connection ->
            if (connection == null) return@nw_listener_set_new_connection_handler
            // Before the handshake, so a device on the internet does not even see the certificate.
            val isLocal = connection.remoteHost()?.let(PeerAddress::staysLocal) == true
            if (!isLocal || connections.trySend(connection).isFailure) nw_connection_cancel(connection)
        }
        nw_listener_start(listener)
        try {
            if (dispatch_semaphore_wait(ready, dispatch_time(DISPATCH_TIME_NOW, HANDSHAKE_TIMEOUT.inWholeNanoseconds)) != 0L) {
                throw FileIOException("Could not start the receiver")
            }
            problem?.let { throw it }
            port = nw_listener_get_port(listener).toInt()
            if (port == 0) throw FileIOException("Receiver did not open a port")
        } catch (error: Throwable) {
            close()
            throw error
        }
    }

    override suspend fun serve(onConnection: suspend (SecureConnection) -> Unit): Unit = coroutineScope {
        val slots = Semaphore(MAX_CONNECTIONS)
        while (true) {
            slots.acquire()
            val network = connections.receiveCatching().getOrThrow()
            launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
                try {
                    val peer = network.startAndAuthenticate(HANDSHAKE_TIMEOUT) ?: return@launch
                    SecureConnection(network, peer).use { connection ->
                        closingOnFailure(AutoCloseable(connection::abort), dispatcher) { onConnection(connection) }
                    }
                } catch (_: FileIOException) {
                    // A lost or unauthenticated connection cannot affect the listener.
                } finally {
                    nw_connection_cancel(network)
                    slots.release()
                }
            }
        }
    }

    override fun close() {
        connections.cancel()
        nw_listener_cancel(listener)
    }
}

internal actual fun localAddresses(): List<String> = memScoped {
    val list = alloc<CPointerVar<ifaddrs>>()
    val host = allocArray<kotlinx.cinterop.ByteVar>(NI_MAXHOST)
    if (getifaddrs(list.ptr) != 0) return@memScoped emptyList()
    try {
        buildList<String> {
            var next = list.value
            while (next != null) {
                val entry = next.pointed
                val address = entry.ifa_addr
                val up = (entry.ifa_flags.toInt() and IFF_UP) != 0
                if (up && address != null && address.pointed.sa_family.toInt() == AF_INET) {
                    if (getnameinfo(address, address.pointed.sa_len.toUInt(), host, NI_MAXHOST.toUInt(), null, 0u, NI_NUMERICHOST) == 0) {
                        host.toKString().takeIf(PeerAddress::isPrivate)?.let(::add)
                    }
                }
                next = entry.ifa_next
            }
        }.distinct()
    } finally {
        freeifaddrs(list.value)
    }
}
