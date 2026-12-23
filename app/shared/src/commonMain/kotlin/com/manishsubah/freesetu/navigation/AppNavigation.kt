package com.manishsubah.freesetu.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.feature.devices.DevicesScreen
import com.manishsubah.freesetu.feature.settings.SettingsScreen
import com.manishsubah.freesetu.feature.transfer.connect.ConnectScreen
import com.manishsubah.freesetu.feature.transfer.connect.ConnectViewModel
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveQuestions
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveSection
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.connect_by_address
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private const val FADE_MILLIS = 200

/** The view model is created here and not in its screen, so leaving the screen does not cancel a transfer. */
@Composable
fun SenderNavigation(connectViewModel: ConnectViewModel = koinViewModel()) {
    val navController = rememberNavController()
    TabNavigation(navController) {
        composable<DevicesRoute> {
            DevicesScreen {
                PrimaryButton(
                    text = stringResource(Res.string.connect_by_address),
                    onClick = { navController.navigate(ConnectRoute) { launchSingleTop = true } },
                )
            }
        }
        composable<ConnectRoute> {
            ConnectScreen(
                viewModel = connectViewModel,
                // Names the screen to close, so a second quick press does nothing.
                onBack = { navController.popBackStack<ConnectRoute>(inclusive = true) },
            )
        }
    }
}

/** The view model is created here, so this device can receive while any screen is open. */
@Composable
fun ReceiverNavigation(receiveViewModel: ReceiveViewModel = koinViewModel()) {
    val navController = rememberNavController()
    TabNavigation(navController) {
        composable<DevicesRoute> {
            DevicesScreen { ReceiveSection(receiveViewModel) }
        }
    }
    // The progress is on the Devices screen.
    ReceiveQuestions(receiveViewModel, onFilesAccepted = { navController.openTab(Tab.Devices) })
}

@Composable
private fun TabNavigation(navController: NavHostController, screens: NavGraphBuilder.() -> Unit) {
    val current by navController.currentBackStackEntryAsState()
    val isInSettings = current?.destination?.hasRoute<SettingsRoute>() == true
    AppScaffold(
        selected = if (isInSettings) Tab.Settings else Tab.Devices,
        onSelect = navController::openTab,
    ) { modifier ->
        NavHost(
            navController = navController,
            startDestination = DevicesRoute,
            modifier = modifier,
            enterTransition = { fadeIn(tween(FADE_MILLIS)) },
            exitTransition = { fadeOut(tween(FADE_MILLIS)) },
        ) {
            screens()
            composable<SettingsRoute> { SettingsScreen() }
        }
    }
}

/** Keeps Devices at the bottom of the stack, so Back always returns there before it closes the app. */
private fun NavHostController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo<DevicesRoute>()
    launchSingleTop = true
}
