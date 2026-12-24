package com.manishsubah.freesetu.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.manishsubah.freesetu.feature.devices.DevicesScreen
import com.manishsubah.freesetu.feature.pairing.match.EnterAddressScreen
import com.manishsubah.freesetu.feature.pairing.match.ShowAddressScreen
import com.manishsubah.freesetu.feature.pairing.scan.ScanCodeScreen
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeScreen
import com.manishsubah.freesetu.feature.settings.SettingsScreen
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveQuestions
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveSection
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveUiState
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.feature.transfer.send.SendScreen
import com.manishsubah.freesetu.feature.transfer.send.SendTarget
import com.manishsubah.freesetu.feature.transfer.send.SendViewModel
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.pair_a_phone
import com.manishsubah.freesetu.resources.pair_with_laptop
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private const val FADE_MILLIS = 200

/** The view model is created here and not in its screen, so leaving the screen does not cancel a transfer. */
@Composable
fun SenderNavigation(sendViewModel: SendViewModel = koinViewModel()) {
    val navController = rememberNavController()
    TabNavigation(navController) {
        composable<DevicesRoute> {
            DevicesScreen(
                onSendTo = { device ->
                    device.address?.let {
                        sendViewModel.onOpen(SendTarget(device.name, it, device.key))
                        navController.open(SendRoute)
                    }
                },
            ) {
                PrimaryButton(stringResource(Res.string.pair_with_laptop), { navController.open(ScanCodeRoute) })
            }
        }
        composable<ScanCodeRoute> {
            ScanCodeScreen(
                onBack = { navController.close<ScanCodeRoute>() },
                onTypeAddress = { navController.replace<ScanCodeRoute>(EnterAddressRoute) },
            )
        }
        composable<EnterAddressRoute> { EnterAddressScreen(onBack = { navController.close<EnterAddressRoute>() }) }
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
            val receivingPort = entry.toRoute<ShowCodeRoute>().receivingPort
            ShowCodeScreen(
                receivingPort = receivingPort,
                onBack = { navController.close<ShowCodeRoute>() },
                onShowAddress = { navController.replace<ShowCodeRoute>(ShowAddressRoute(receivingPort)) },
            )
        }
        composable<ShowAddressRoute> { entry ->
            ShowAddressScreen(
                receivingPort = entry.toRoute<ShowAddressRoute>().receivingPort,
                onBack = { navController.close<ShowAddressRoute>() },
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

/** Closes [R] first, so its QR code stops working and a device can pair in only one way at a time. */
private inline fun <reified R : Route> NavHostController.replace(route: Route) = navigate(route) {
    popUpTo<R> { inclusive = true }
    launchSingleTop = true
}

/** Names the screen to close, so a second quick press does nothing. */
private inline fun <reified R : Route> NavHostController.close() {
    popBackStack<R>(inclusive = true)
}

/** Keeps Devices at the bottom of the stack, so Back always returns there before it closes the app. */
private fun NavHostController.openTab(tab: Tab) = navigate(tab.route) {
    popUpTo<DevicesRoute>()
    launchSingleTop = true
}
