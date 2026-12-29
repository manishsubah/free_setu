package com.manishsubah.freesetu.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.feature.devices.DevicesScreen
import com.manishsubah.freesetu.feature.pairing.PairDeviceScreen
import com.manishsubah.freesetu.feature.pairing.match.ChooseDeviceScreen
import com.manishsubah.freesetu.feature.pairing.match.ShowAddressScreen
import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scan.ScanCodeScreen
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeScreen
import com.manishsubah.freesetu.feature.settings.SettingsScreen
import com.manishsubah.freesetu.feature.transfer.history.HistoryScreen
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveQuestions
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveSection
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveUiState
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.feature.transfer.send.SendScreen
import com.manishsubah.freesetu.feature.transfer.send.SendSection
import com.manishsubah.freesetu.feature.transfer.send.SendTarget
import com.manishsubah.freesetu.feature.transfer.send.SendViewModel
import com.manishsubah.freesetu.feature.transfer.send.SharedFilesSection
import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.pair_device
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private const val ENTER_MS = 220
private const val EXIT_MS = 130

private fun androidx.navigation.NavDestination.isTab() =
    hasRoute<DevicesRoute>() || hasRoute<HistoryRoute>() || hasRoute<SettingsRoute>()

/** The view models are created here, because several screens show the same transfer, and files can arrive on any screen. */
@Composable
fun AppNavigation(sendViewModel: SendViewModel = koinViewModel(), receiveViewModel: ReceiveViewModel = koinViewModel()) {
    val navController = rememberNavController()
    TabNavigation(navController) {
        composable<DevicesRoute> {
            val pending by sendViewModel.pending.collectAsStateWithLifecycle()
            DevicesScreen(
                resumable = pending.map { it.peer }.toSet(),
                onSendTo = { device, addresses ->
                    sendViewModel.onOpen(SendTarget(device.name, addresses, device.key))
                    navController.open(SendRoute)
                },
                aboveDevices = { SharedFilesSection(sendViewModel) },
            ) {
                PrimaryButton(stringResource(Res.string.pair_device), { navController.open(PairRoute) }, Modifier.fillMaxWidth())
                SendSection(sendViewModel, onOpen = { navController.open(SendRoute) })
                ReceiveSection(receiveViewModel)
            }
        }
        composable<SendRoute> { SendScreen(sendViewModel, onBack = { navController.close<SendRoute>() }) }
        pairingScreens(navController, receiveViewModel)
    }
    // Files from another app need a device, whatever screen was open before.
    // File progress changes frequently. Only a change to the shared selection affects navigation.
    val shared by remember(sendViewModel) {
        sendViewModel.state.map { it.sharedFiles }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    LaunchedEffect(shared) {
        if (shared.isNotEmpty()) navController.openTab(Tab.Devices)
    }
    // The progress is on the Devices screen.
    ReceiveQuestions(receiveViewModel, onFilesAccepted = { navController.openTab(Tab.Devices) })
}

private fun NavGraphBuilder.pairingScreens(navController: NavHostController, receiveViewModel: ReceiveViewModel) {
    val onDone = { navController.openTab(Tab.Devices) }
    composable<PairRoute> {
        val receiveState by receiveViewModel.state.collectAsStateWithLifecycle()
        PairDeviceScreen(
            receivingPort = (receiveState as? ReceiveUiState.Listening)?.port,
            onBack = { navController.close<PairRoute>() },
            onFind = { navController.open(ChooseDeviceRoute) },
            onScan = { navController.open(ScanCodeRoute) }.takeIf { getKoin().getOrNull<CodeScanner>() != null },
            onShow = { port: Int -> navController.open(ShowCodeRoute(port)) }
                .takeIf { receiveState != ReceiveUiState.Failed },
        )
    }
    composable<ScanCodeRoute> {
        ScanCodeScreen(
            onBack = { navController.close<ScanCodeRoute>() },
            onDone = onDone,
            onCannotScan = { navController.replace<ScanCodeRoute>(ChooseDeviceRoute) },
        )
    }
    composable<ChooseDeviceRoute> {
        ChooseDeviceScreen(onBack = { navController.close<ChooseDeviceRoute>() }, onDone = onDone)
    }
    composable<ShowCodeRoute> { entry ->
        val receivingPort = entry.toRoute<ShowCodeRoute>().receivingPort
        ShowCodeScreen(
            receivingPort = receivingPort,
            onBack = { navController.close<ShowCodeRoute>() },
            onDone = onDone,
            onShowAddress = { navController.replace<ShowCodeRoute>(ShowAddressRoute(receivingPort)) },
        )
    }
    composable<ShowAddressRoute> { entry ->
        ShowAddressScreen(
            receivingPort = entry.toRoute<ShowAddressRoute>().receivingPort,
            onBack = { navController.close<ShowAddressRoute>() },
            onDone = onDone,
        )
    }
}

@Composable
private fun TabNavigation(navController: NavHostController, screens: NavGraphBuilder.() -> Unit) {
    val phone = koinInject<DeviceKind>() == DeviceKind.Phone
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val current by navController.currentBackStackEntryAsState()
    val selected = when {
        current?.destination?.hasRoute<HistoryRoute>() == true -> Tab.History
        current?.destination?.hasRoute<SettingsRoute>() == true -> Tab.Settings
        else -> Tab.Devices
    }
    // Desktop preview handlers need a focused descendant, even before the first Tab press.
    val activeTab = remember { FocusRequester() }
    LaunchedEffect(current) {
        if (!phone && current?.destination?.isTab() == true) activeTab.requestFocus()
    }
    AppScaffold(
        selected = selected,
        selectedModifier = if (phone) Modifier else Modifier.focusRequester(activeTab),
        onSelect = { tab ->
            if (tab != selected || current?.destination?.isTab() != true) navController.openTab(tab)
        },
    ) { modifier ->
        NavHost(
            navController = navController,
            startDestination = DevicesRoute,
            modifier = modifier,
            enterTransition = {
                // The bottom bar already animates the selected tab. Avoid two full-screen layers on phones.
                when {
                    phone && targetState.destination.isTab() -> EnterTransition.None
                    phone -> slideInHorizontally(tween(ENTER_MS, easing = LinearOutSlowInEasing)) { direction * it / 12 }
                    targetState.destination.isTab() -> fadeIn(tween(ENTER_MS))
                    else -> fadeIn(tween(ENTER_MS)) + slideInHorizontally(
                        tween(ENTER_MS, easing = LinearOutSlowInEasing),
                    ) { direction * it / 12 }
                }
            },
            exitTransition = {
                if (phone) ExitTransition.None else fadeOut(tween(EXIT_MS))
            },
            popEnterTransition = {
                if (phone) EnterTransition.None else fadeIn(tween(ENTER_MS))
            },
            popExitTransition = {
                val fade = fadeOut(tween(EXIT_MS))
                when {
                    phone && initialState.destination.isTab() -> ExitTransition.None
                    phone -> slideOutHorizontally(tween(EXIT_MS)) { direction * it / 12 }
                    initialState.destination.isTab() -> fade
                    else -> fade + slideOutHorizontally(tween(EXIT_MS)) { direction * it / 12 }
                }
            },
        ) {
            screens()
            composable<HistoryRoute> { HistoryScreen(onDevices = { navController.openTab(Tab.Devices) }) }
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
