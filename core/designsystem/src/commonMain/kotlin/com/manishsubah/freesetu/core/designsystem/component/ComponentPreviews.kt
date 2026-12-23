package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.manishsubah.freesetu.core.designsystem.theme.FreeSetuTheme

@Preview
@Composable
private fun LightPreview() = AllComponents(isDark = false)

@Preview
@Composable
private fun DarkPreview() = AllComponents(isDark = true)

@Composable
private fun AllComponents(isDark: Boolean) = FreeSetuTheme(isDark) {
    Surface {
        ScreenColumn {
            SuccessMessage("Sent photo.jpg")
            ErrorMessage("No answer")
            LoadingMessage("Connecting…")
            LabeledProgressBar(fraction = 0.4f, label = "4.0 MB of 10.0 MB")
            Panel {
                PanelTitle("Is this the key shown on the phone?")
                KeyText("0123456789abcdef".repeat(4))
                ChoiceButtons(noText = "Refuse", onNo = {}, yesText = "Allow", onYes = {})
            }
        }
    }
}
