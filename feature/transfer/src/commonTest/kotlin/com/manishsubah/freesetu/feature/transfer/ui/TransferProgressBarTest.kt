package com.manishsubah.freesetu.feature.transfer.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class TransferProgressBarTest {
    @Test
    fun percentageDoesNotAnnounceCompletionBeforeTheLastByte() {
        assertEquals(0, progressPercent(0, 100))
        assertEquals(33, progressPercent(1, 3))
        assertEquals(99, progressPercent(Long.MAX_VALUE - 1, Long.MAX_VALUE))
        assertEquals(100, progressPercent(Long.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(100, progressPercent(0, 0))
    }
}
