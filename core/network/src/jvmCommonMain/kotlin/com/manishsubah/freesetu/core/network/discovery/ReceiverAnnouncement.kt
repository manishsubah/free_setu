package com.manishsubah.freesetu.core.network.discovery

import com.manishsubah.freesetu.core.domain.KeyFingerprint
import com.manishsubah.freesetu.core.network.toHex
import java.security.MessageDigest

/** Long enough that two announcements on one network never have the same salt. */
internal const val SALT_BYTES = 8

internal const val RECEIVER_TYPE = "_freesetu._tcp"

internal const val VERSION = "1"
internal const val VERSION_KEY = "v"
internal const val SERVICE_NAME_START = "freesetu-"
private const val SALT_KEY = "salt"
private const val ID_KEY = "id"
private const val PURPOSE = "freesetu-discovery-1"
private const val ID_BYTES = 8
private const val SALT_CHARACTERS_IN_NAME = 8

/**
 * Says that a device can receive files, but not which device. Only somebody who knows its [key] can calculate the id
 * again. A new [salt] gives a new id, so nobody else can recognize the device on its next network.
 */
internal fun receiverAnnouncement(key: KeyFingerprint, port: Int, salt: String) = AnnouncedService(
    type = RECEIVER_TYPE,
    name = SERVICE_NAME_START + salt.take(SALT_CHARACTERS_IN_NAME),
    port = port,
    properties = mapOf(VERSION_KEY to VERSION, SALT_KEY to salt, ID_KEY to announcedId(key, salt)),
)

/** Which of these [keys] the announcement with these [properties] claims to have, or null when it is none of them. */
internal fun announcedKey(properties: Map<String, String>, keys: Set<KeyFingerprint>): KeyFingerprint? {
    if (properties[VERSION_KEY] != VERSION) return null
    val salt = properties[SALT_KEY]?.takeIf(::isSalt) ?: return null
    return keys.find { announcedId(it, salt) == properties[ID_KEY] }
}

private fun isSalt(text: String) = text.length == 2 * SALT_BYTES && text.all { it in '0'..'9' || it in 'a'..'f' }

private fun announcedId(key: KeyFingerprint, salt: String): String {
    val text = listOf(PURPOSE, salt, key.hex).joinToString("|")
    return MessageDigest.getInstance("SHA-256").digest(text.encodeToByteArray()).copyOf(ID_BYTES).toHex()
}
