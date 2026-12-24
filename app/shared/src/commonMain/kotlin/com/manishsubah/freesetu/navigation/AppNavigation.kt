package com.manishsubah.freesetu.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.manishsubah.freesetu.core.designsystem.component.PrimaryButton
import com.manishsubah.freesetu.core.designsystem.component.SecondaryButton
import com.manishsubah.freesetu.feature.devices.DevicesScreen
import com.manishsubah.freesetu.feature.pairing.scan.ScanCodeScreen
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeScreen
import com.manishsubah.freesetu.feature.settings.SettingsScreen
import com.manishsubah.freesetu.feature.transfer.connect.ConnectScreen
import com.manishsubah.freesetu.feature.transfer.connect.ConnectViewModel
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveQuestions
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveSection
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveUiState
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.feature.transfer.send.SendScreen
import com.manishsubah.freesetu.feature.transfer.send.SendTarget
import com.manishsubah.freesetu.feature.transfer.send.SendViewModel
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.connect_by_address
import com.manishsubah.freesetu.resources.pair_a_phone
import com.manishsubah.freesetu.resources.pair_with_code
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private const val FADE_MILLIS = 200

/** The view models are created here and not in their screens, so leaving a screen does not cancel a transfer. */
@Composable
fun SenderNavigation(
    connectViewModel: ConnectViewModel = koinViewModel(),
    sendViewModel: SendViewModel = koinViewModel(),
) {
    val navController = rememberNavController()
    val openSendScreen = { target: SendTarget ->
        sendViewModel.onOpen(target)
        navController.open(SendRoute)
    }
    TabNavigation(navController) {
        composable<DevicesRoute> {
            DevicesScreen(
                onSendTo = { device ->
                    device.address?.let { openSendScreen(SendTarget(device.name, it, device.key)) }
                },
            ) {
                PrimaryButton(stringResource(Res.string.pair_with_code), { navController.open(ScanCodeRoute) })
                SecondaryButton(stringResource(Res.string.connect_by_address), { navController.open(ConnectRoute) })
            }
        }
        composable<ScanCodeRoute> { ScanCodeScreen(onBack = { navController.close<ScanCodeRoute>() }) }
        composable<ConnectRoute> {
            ConnectScreen(
                viewModel = connectViewModel,
                onBack = { navController.close<ConnectRoute>() },
                onSendFiles = openSendScreen,
            )
        }
        composable<SendRoute> { SendScreen(sendViewModel, onBack = { navController.close<SendRoute>() }) }
    }
}

/** The view model is created here, so this device can receive while any screen is open. */
@Composable
fun ReceiverNavigation(receiveViewModel: ReceiveViewModel = koinViewModel()) {
    val navController = rememberNavController()
    val receiveState by receiveViewModel.state.collectAsStateWithLifecycle()
    TabNavigation(navController) {
        composable<DevicesRoute> {
            DevicesScreen {
                // Until this device listens, a paired phone could not send anything.
                (receiveState as? ReceiveUiState.Listening)?.let {
                    PrimaryButton(stringResource(Res.string.pair_a_phone), { navController.open(ShowCodeRoute(it.port)) })
                }
                ReceiveSection(receiveViewModel)
            }
        }
        composable<ShowCodeRoute> { entry ->
            ShowCodeScreen(
                receivingPort = entry.toRoute<ShowCodeRoute>().receivingPort,
                onBack = { navController.close<ShowCodeRoute>() },
            )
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

/** A second quick press does not open the screen twice. */
private fun NavHostController.open(route: Route) = navigate(route) { launchSingleTop = true }

/** Names the screen to close, so a second quick press does nothing. */
private inline fun <reified R : Route> NavHostController.close() {
    popBackStack<R>(inclusive = true)
}

/** Keeps Devices at the bottom of the stack, so Back always returns there before it closes the app. */
private fun NavHostController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo<DevicesRoute>()
    launchSingleTop = true
}
