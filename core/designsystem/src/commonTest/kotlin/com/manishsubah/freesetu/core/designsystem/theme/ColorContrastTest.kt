package com.manishsubah.freesetu.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertTrue

/** The accessibility standard WCAG AA asks for this much contrast between normal text and its background. */
private const val MIN_TEXT_CONTRAST = 4.5f

class ColorContrastTest {

    @Test
    fun textIsReadableInLightTheme() = assertReadable(LightColors)

    @Test
    fun textIsReadableInDarkTheme() = assertReadable(DarkColors)

    private fun assertReadable(colors: ColorScheme) = with(colors) {
        val backgrounds = mapOf(
            "surface" to surface,
            "panel" to surfaceContainerHighest,
            "navigation" to surfaceContainer,
        )
        val textColors =
            mapOf("text" to onSurface, "quiet text" to onSurfaceVariant, "primary" to primary, "error" to error)
        for ((background, backgroundColor) in backgrounds) {
            for ((text, textColor) in textColors) assertContrast("$text on $background", textColor, backgroundColor)
        }
        assertContrast("primary button", onPrimary, primary)
        assertContrast("primary container", onPrimaryContainer, primaryContainer)
        assertContrast("secondary container", onSecondaryContainer, secondaryContainer)
        assertContrast("error container", onErrorContainer, errorContainer)
    }

    private fun assertContrast(name: String, text: Color, background: Color) {
        val (dark, light) = listOf(text.luminance(), background.luminance()).sorted()
        val contrast = (light + 0.05f) / (dark + 0.05f)
        assertTrue(contrast >= MIN_TEXT_CONTRAST, "$name has a contrast of only $contrast")
    }
}
