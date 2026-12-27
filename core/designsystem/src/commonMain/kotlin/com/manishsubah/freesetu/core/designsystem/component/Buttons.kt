package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.designsystem.theme.Spacing

/** The main action of a screen. Show only one at a time. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 48.dp).keyboardFocusRing(), shape = MaterialTheme.shapes.medium) {
        Text(text)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).keyboardFocusRing(),
        shape = MaterialTheme.shapes.medium,
        // Material's default outline is hard to see on a panel.
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text(text)
    }
}

/** Two answers to a question. They move below each other when large text does not fit in one row. */
@Composable
fun ChoiceButtons(
    noText: String,
    onNo: () -> Unit,
    yesText: String,
    onYes: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        SecondaryButton(noText, onNo)
        PrimaryButton(yesText, onYes)
    }
}
