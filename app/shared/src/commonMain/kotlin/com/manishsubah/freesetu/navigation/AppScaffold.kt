package com.manishsubah.freesetu.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.manishsubah.freesetu.core.designsystem.component.keyboardFocusRing
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Material's limit between a phone held upright and anything wider. */
private val WideLayoutMinWidth = 600.dp

/** Tabs below the content on a narrow screen, and beside it on a wide one. */
@Composable
fun AppScaffold(
    selected: Tab,
    selectedModifier: Modifier,
    onSelect: (Tab) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().tabShortcuts(onSelect)) {
        // Keep vertical space for controls in short split-screen windows.
        val isWide = maxWidth >= WideLayoutMinWidth || (maxWidth >= 480.dp && maxHeight < 400.dp)
        // One Scaffold for both layouts, so the content keeps its state when the window is resized.
        Row {
            if (isWide) SideTabs(selected, selectedModifier, onSelect)
            Scaffold(
                modifier = if (isWide) Modifier.consumeWindowInsets(sideInsets()) else Modifier,
                bottomBar = { if (!isWide) BottomTabs(selected, selectedModifier, onSelect) },
                // The app surface already paints the background.
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0),
            ) { padding ->
                content(Modifier.padding(padding).consumeWindowInsets(padding))
            }
        }
    }
}

@Composable
private fun sideInsets() = NavigationRailDefaults.windowInsets.only(WindowInsetsSides.Start)

@Composable
private fun BottomTabs(selected: Tab, selectedModifier: Modifier, onSelect: (Tab) -> Unit) = NavigationBar(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    Tab.entries.forEach { tab ->
        NavigationBarItem(
            modifier = (if (tab == selected) selectedModifier else Modifier).keyboardFocusRing(),
            selected = tab == selected,
            onClick = { onSelect(tab) },
            icon = { TabIcon(tab) },
            label = { Text(stringResource(tab.label)) },
        )
    }
}

@Composable
private fun SideTabs(selected: Tab, selectedModifier: Modifier, onSelect: (Tab) -> Unit) = NavigationRail(
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Tab.entries.forEach { tab ->
            NavigationRailItem(
                modifier = (if (tab == selected) selectedModifier else Modifier).keyboardFocusRing(),
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { TabIcon(tab) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}

/** No description, because the label next to it already says the same. */
@Composable
private fun TabIcon(tab: Tab) = Icon(painterResource(tab.icon), contentDescription = null)
