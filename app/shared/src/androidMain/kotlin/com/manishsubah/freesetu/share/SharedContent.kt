package com.manishsubah.freesetu.share

/**
 * Another app chooses the shared address, so it could point to private files of this app. They could then leave the
 * device in an ordinary transfer. Only content that belongs to another app is accepted, and never a path.
 */
internal fun isSafeToShare(scheme: String?, authority: String?, ownPackage: String): Boolean {
    // Android can put the number of a user profile in front, such as 10@media.
    val owner = authority?.substringAfterLast('@')?.lowercase()
    if (scheme != "content" || owner.isNullOrEmpty()) return false
    return owner != ownPackage && !owner.startsWith("$ownPackage.")
}
