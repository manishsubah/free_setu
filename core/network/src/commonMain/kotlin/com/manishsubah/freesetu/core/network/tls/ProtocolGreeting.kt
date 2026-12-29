package com.manishsubah.freesetu.core.network.tls

import com.manishsubah.freesetu.core.domain.FileIOException as IOException

private const val PROTOCOL_VERSION = 4

/**
 * Exchanges protocol versions. The client must do this before it reports success: only the server's
 * answer proves that the server accepted the client's key.
 */
internal fun SecureConnection.greetAsClient() {
    output.write(PROTOCOL_VERSION)
    requireSameVersion(input.read())
}

internal fun SecureConnection.greetAsServer() {
    val version = input.read()
    output.write(PROTOCOL_VERSION)
    requireSameVersion(version)
}

private fun requireSameVersion(version: Int) {
    if (version != PROTOCOL_VERSION) throw IOException("The other device closed the connection or uses another version")
}
