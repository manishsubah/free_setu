package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdaptiveScreenTest {
    @Test
    fun compactPaddingForNarrowOrShortWindows() {
        assertTrue(pagePadding(320.dp, 700.dp) < pagePadding(840.dp, 720.dp))
        assertTrue(pagePadding(840.dp, 360.dp) < pagePadding(840.dp, 720.dp))
    }

    @Test
    fun reservesSpaceForBothPanesAndGutters() {
        assertFalse(fitsTwoPanes(711.dp, 1f))
        assertTrue(fitsTwoPanes(712.dp, 1f))
        assertFalse(fitsTwoPanes(600.dp, .8f))
    }

    @Test
    fun enlargedTextNeedsMoreSpace() {
        assertFalse(fitsTwoPanes(760.dp, 1.3f))
        assertTrue(fitsTwoPanes(920.dp, 1.3f))
        assertFalse(fitsTwoPanes(1040.dp, 2f))
    }
}
