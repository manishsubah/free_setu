package com.manishsubah.freesetu.core.domain

/** Connects from this device to another one. */
interface PeerConnector {
    /** This device's own key, for the user to compare on the other screen. */
    suspend fun ownKey(): KeyFingerprint

    /**
     * Connects only if the other device has [trustedPeer]'s key.
     *
     * Pass null when its key is not known yet. That never connects, and returns [ConnectOutcome.UntrustedPeer]
     * with the key, so the user can check it.
     */
    suspend fun connect(address: PeerAddress, trustedPeer: KeyFingerprint?): ConnectOutcome
}

sealed interface ConnectOutcome {
    /** Both devices accepted each other's key. */
    data class Connected(val peer: KeyFingerprint) : ConnectOutcome

    /** Why there is no connection. */
    sealed interface Problem : ConnectOutcome

    /** The other device answered with a key that is not trusted. This could be an attacker. */
    data class UntrustedPeer(val key: KeyFingerprint) : Problem

    /** We trust the other device, but it does not trust us yet. */
    data object NotAcceptedByPeer : Problem

    data object Unreachable : Problem

    data object Failed : Problem
}
