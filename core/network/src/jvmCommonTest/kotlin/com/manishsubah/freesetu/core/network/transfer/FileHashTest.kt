package com.manishsubah.freesetu.core.network.transfer

import kotlin.test.Test
import kotlin.test.assertEquals

class FileHashTest {
    @Test
    fun incrementalHashMatchesTheSha256KnownAnswer() {
        val hash = FileHash()
        hash.add("ab-unused".encodeToByteArray(), 2)
        hash.add("c-unused".encodeToByteArray(), 1)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash.finish())
    }
}
