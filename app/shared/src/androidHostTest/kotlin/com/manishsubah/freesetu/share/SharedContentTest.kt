package com.manishsubah.freesetu.share

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SharedContentTest {

    private val ownPackage = "com.manishsubah.freesetu"

    @Test
    fun filesOfOtherAppsAreAccepted() {
        for (authority in listOf("media", "com.android.externalstorage.documents", "com.manishsubah.freesetup.files", "0@media")) {
            assertTrue(isSafeToShare("content", authority, ownPackage), authority)
        }
    }

    /** With such a path, another app could make this one send its own private files. */
    @Test
    fun pathsAreRefused() {
        for (scheme in listOf("file", "android.resource", "FILE", "http", "", null)) {
            assertFalse(isSafeToShare(scheme, "media", ownPackage), "$scheme")
        }
    }

    @Test
    fun contentOfThisAppIsRefused() {
        val authorities = listOf(ownPackage, "$ownPackage.files", "0@$ownPackage.files", "COM.Manishsubah.freesetu.files", "", null)
        for (authority in authorities) {
            assertFalse(isSafeToShare("content", authority, ownPackage), "$authority")
        }
    }
}
