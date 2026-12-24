package com.manishsubah.freesetu

import java.awt.EventQueue
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopFilePickerTest {

    private var dialogs = 0
    private val picked = mutableListOf<Int>()
    private var answer = listOf(Path.of("a.txt"), Path.of("b.txt"))
    private val picker = DesktopFilePicker { dialogs++; answer }

    @Test
    fun aDoubleClickOpensOnlyOneDialog() {
        click(times = 2)
        assertEquals(1, dialogs)
        assertEquals(listOf(2), picked)
        click()
        assertEquals(2, dialogs)
    }

    @Test
    fun nothingHappensWhenTheUserCancels() {
        answer = emptyList()
        click()
        assertEquals(1, dialogs)
        assertEquals(emptyList(), picked)
    }

    /** All clicks come before the dialog has had time to open. */
    private fun click(times: Int = 1) {
        EventQueue.invokeAndWait { repeat(times) { picker.open("Title") { picked += it.size } } }
        EventQueue.invokeAndWait { /* Waits until the dialog has closed. */ }
    }
}
