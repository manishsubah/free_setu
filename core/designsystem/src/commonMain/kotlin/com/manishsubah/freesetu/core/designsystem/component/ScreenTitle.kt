package com.manishsubah.freesetu.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.designsystem.resources.Res
import com.manishsubah.freesetu.core.designsystem.resources.arrow_back
import com.manishsubah.freesetu.core.designsystem.resources.back
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val ButtonSize = 48.dp

/** [onBack] is null on screens that have nothing to go back to. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier, onBack: (() -> Unit)? = null) {
    Row(modifier = modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(Modifier.size(ButtonSize)) {
                IconButton(modifier = Modifier.initialKeyboardFocus().keyboardFocusRing(), onClick = onBack) {
                    Icon(painterResource(Res.drawable.arrow_back), contentDescription = stringResource(Res.string.back))
                }
            }
        }
        Text(
            text = text,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        // As wide as the button, so the title stays in the middle.
        if (onBack != null) Box(Modifier.size(ButtonSize))
    }
}
