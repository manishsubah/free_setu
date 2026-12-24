package com.manishsubah.freesetu.core.domain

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
