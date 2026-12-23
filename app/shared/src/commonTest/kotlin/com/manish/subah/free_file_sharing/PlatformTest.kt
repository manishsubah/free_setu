package com.manish.subah.free_file_sharing

import kotlin.test.Test
import kotlin.test.assertTrue

class PlatformTest {

    @Test
    fun platformHasName() {
        assertTrue(getPlatform().name.isNotBlank())
    }
}
