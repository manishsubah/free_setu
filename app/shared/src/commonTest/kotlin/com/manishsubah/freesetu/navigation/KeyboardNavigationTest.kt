package com.manishsubah.freesetu.navigation

import androidx.compose.ui.input.key.Key
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyboardNavigationTest {
    @Test
    fun controlOrCommandSelectsOnlyATab() {
        listOf(Key.One, Key.Two, Key.Three).zip(Tab.entries).forEach { (key, tab) ->
            assertEquals(tab, tabShortcut(key, true, false, false, false))
            assertEquals(tab, tabShortcut(key, false, true, false, false))
        }
    }

    @Test
    fun leavesTypingActivationAndAssistiveChordsAlone() {
        assertNull(tabShortcut(Key.One, false, false, false, false))
        assertNull(tabShortcut(Key.Two, true, false, true, false))
        assertNull(tabShortcut(Key.Three, false, true, false, true))
        assertNull(tabShortcut(Key.One, true, true, false, false))
        for (key in listOf(Key.Enter, Key.Spacebar, Key.Tab, Key.Escape, Key.Delete, Key.Four)) {
            assertNull(tabShortcut(key, true, false, false, false))
        }
    }
}
