package com.manishsubah.freesetu.core.domain

/** Gives this device's own key, which other devices use to recognize it. */
fun interface OwnKey {
    suspend fun read(): KeyFingerprint
}
