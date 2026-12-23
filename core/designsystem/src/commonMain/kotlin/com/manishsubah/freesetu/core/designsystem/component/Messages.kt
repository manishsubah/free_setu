package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign

@Composable
fun SuccessMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.announced(),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
    )
}

@Composable
fun ErrorMessage(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.announced(),
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Center,
    )
}

@Composable
fun LoadingMessage(text: String, modifier: Modifier = Modifier) {
    CircularProgressIndicator()
    Text(text = text, modifier = modifier.announced(), textAlign = TextAlign.Center)
}

/** Screen readers announce the text when it changes, so a user who cannot see the screen knows what happened. */
private fun Modifier.announced() = semantics { liveRegion = LiveRegionMode.Polite }
