package com.manishsubah.freesetu.feature.transfer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.designsystem.theme.Spacing

/**
 * Leaves room for the buttons, and cuts the fifth row in half to show that more follow.
 * The list must have a limit, because it scrolls inside a page that scrolls too.
 */
private val MaxListHeight = 272.dp

/** Creates only the rows that are visible, so a thousand files are no problem. */
@Composable
fun <T> FileList(files: List<T>, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    LazyColumn(modifier.fillMaxWidth().heightIn(max = MaxListHeight)) {
        // The position is the key: two files can have the same name, and the list never changes while it is shown.
        itemsIndexed(files, key = { index, _ -> index }) { index, file ->
            if (index > 0) HorizontalDivider()
            row(file)
        }
    }
}

/** Shows the whole [name], so "photo.jpg.exe" cannot hide its ending. */
@Composable
fun FileRow(name: String, detail: String, modifier: Modifier = Modifier, isProblem: Boolean = false) {
    // Read as one item by screen readers.
    Column(modifier.fillMaxWidth().padding(vertical = Spacing.small).semantics(mergeDescendants = true) {}) {
        Text(name)
        Text(
            text = detail,
            color = if (isProblem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
