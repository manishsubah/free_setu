package com.manishsubah.freesetu

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class OwnDeviceTest {

    @Test
    fun aComputerWithoutANameIsCalledLaptop() {
        mapOf(
            "Office Mac\n" to "Office Mac",
            "DESKTOP-7QK2" to "DESKTOP-7QK2",
            "" to "Laptop",
            null to "Laptop",
        ).forEach { (systemName, name) -> assertEquals(name, laptopName(systemName).value) }
    }

    @Test
    fun theNameIsFoundWithoutWaitingForTheNetwork() {
        val time = measureTime { ownDevice() }
        assertTrue(time < 3.seconds, "Took $time")
    }
}
