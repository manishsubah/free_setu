package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.KeyFingerprint

sealed interface ConnectionResult {
    /**
     * The other device's key is correct. It may still refuse ours: in TLS 1.3 the client finishes first,
     * so a refusal appears as an error on the first read. [greetAsClient] checks for this.
     */
    class Connected(val connection: SecureConnection) : ConnectionResult

    /** A device answered, but with a different key. This could be an attacker. */
    data class UntrustedPeer(val key: KeyFingerprint) : ConnectionResult

    /** The other device showed the right key, but hung up before we finished. It probably refused our key. */
    data object ClosedByPeer : ConnectionResult

    /** A device answered, but a secure connection was not possible. */
    data object HandshakeFailed : ConnectionResult

    data object Unreachable : ConnectionResult
}
