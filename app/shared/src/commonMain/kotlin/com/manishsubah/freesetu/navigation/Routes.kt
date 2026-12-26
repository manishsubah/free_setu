package com.manishsubah.freesetu.navigation

import com.manishsubah.freesetu.resources.Res
import com.manishsubah.freesetu.resources.devices
import com.manishsubah.freesetu.resources.history
import com.manishsubah.freesetu.resources.tab_history
import com.manishsubah.freesetu.resources.settings
import com.manishsubah.freesetu.resources.tab_devices
import com.manishsubah.freesetu.resources.tab_settings
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

/** Every screen of the app. Serializable, so Android can restore the open screen after it stops the app. */
sealed interface Route

@Serializable
data object DevicesRoute : Route

@Serializable
data object PairRoute : Route

@Serializable
data object ScanCodeRoute : Route

@Serializable
data object ChooseDeviceRoute : Route

/** [receivingPort] is where this device receives files. */
@Serializable
data class ShowCodeRoute(val receivingPort: Int) : Route

@Serializable
data class ShowAddressRoute(val receivingPort: Int) : Route

@Serializable
data object SendRoute : Route

@Serializable
data object HistoryRoute : Route

@Serializable
data object SettingsRoute : Route

/** The screens in the navigation bar. */
enum class Tab(val route: Route, val label: StringResource, val icon: DrawableResource) {
    Devices(DevicesRoute, Res.string.tab_devices, Res.drawable.devices),
    History(HistoryRoute, Res.string.tab_history, Res.drawable.history),
    Settings(SettingsRoute, Res.string.tab_settings, Res.drawable.settings),
}
