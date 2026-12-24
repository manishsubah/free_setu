package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.DeviceRole
import com.manishsubah.freesetu.feature.devices.DevicesViewModel
import com.manishsubah.freesetu.feature.pairing.match.ShowAddressViewModel
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeViewModel
import com.manishsubah.freesetu.feature.settings.SettingsViewModel
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication

/** Koin finds a missing class only while the app runs, so this test looks for it first. */
@OptIn(ExperimentalCoroutinesApi::class)
class DependenciesTest {

    /** This dispatcher never runs by itself, so creating a view model does not start any real work. */
    @BeforeTest
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun everythingTheScreensNeedCanBeCreated() {
        val koin = koinApplication { modules(platformModules()) }.koin
        assertEquals(DeviceRole.Receives, koin.get<DeviceRole>())
        koin.get<ReceiveViewModel>()
        koin.get<ShowCodeViewModel> { parametersOf(48620) }
        koin.get<ShowAddressViewModel> { parametersOf(48620) }
        koin.get<DevicesViewModel>()
        koin.get<SettingsViewModel>()
    }
}
