package com.manishsubah.freesetu.core.network

import java.security.SecureRandom

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

/** Unpredictable, so it is safe for secrets. */
internal fun randomHex(bytes: Int): String = ByteArray(bytes).also(SecureRandom()::nextBytes).toHex()
