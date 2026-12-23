package com.manishsubah.freesetu.feature.transfer.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class FileSizeTextTest {
    @Test
    fun picksAReadableUnitAndRoundsDown() {
        mapOf(
            0L to "0 B",
            999L to "999 B",
            1_000L to "1.0 KB",
            999_999L to "999.9 KB",
            4_300_000_000L to "4.3 GB",
            4_299_999_999L to "4.2 GB",
            Long.MAX_VALUE to "9223372.0 TB",
        ).forEach { (bytes, text) -> assertEquals(text, fileSizeText(bytes)) }
    }
}
