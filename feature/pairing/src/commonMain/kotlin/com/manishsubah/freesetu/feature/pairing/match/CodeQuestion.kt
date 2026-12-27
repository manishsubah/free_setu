package com.manishsubah.freesetu.feature.pairing.match

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.manishsubah.freesetu.core.designsystem.component.ChoiceButtons
import com.manishsubah.freesetu.core.designsystem.component.Panel
import com.manishsubah.freesetu.core.designsystem.component.PanelTitle
import com.manishsubah.freesetu.core.domain.MatchingQuestion
import com.manishsubah.freesetu.feature.pairing.resources.Res
import com.manishsubah.freesetu.feature.pairing.resources.code_differs
import com.manishsubah.freesetu.feature.pairing.resources.code_help
import com.manishsubah.freesetu.feature.pairing.resources.code_matches
import com.manishsubah.freesetu.feature.pairing.resources.code_title
import org.jetbrains.compose.resources.stringResource

private val DigitSpacing = 6.sp

/** The same on both devices, so the user sees at once what to compare. */
@Composable
internal fun CodeQuestion(question: MatchingQuestion, onAnswer: (Boolean) -> Unit) = Panel {
    PanelTitle(stringResource(Res.string.code_title, question.device.name.value))
    Digits(question.code.digits)
    Text(stringResource(Res.string.code_help), textAlign = TextAlign.Center)
    ChoiceButtons(
        noText = stringResource(Res.string.code_differs),
        onNo = { onAnswer(false) },
        yesText = stringResource(Res.string.code_matches),
        onYes = { onAnswer(true) },
    )
}

@Composable
private fun Digits(digits: String) = Text(
    text = digits,
    // Otherwise a screen reader says "four hundred eighty-two thousand", which is hard to compare.
    modifier = Modifier.clearAndSetSemantics { contentDescription = digits.toList().joinToString(" ") },
    style = MaterialTheme.typography.displayMedium,
    letterSpacing = DigitSpacing,
    maxLines = 1,
    autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.displayMedium.fontSize),
)
