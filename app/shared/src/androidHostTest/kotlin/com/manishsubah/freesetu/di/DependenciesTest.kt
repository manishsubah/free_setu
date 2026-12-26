package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.core.domain.DeviceKind
import com.manishsubah.freesetu.feature.devices.DevicesViewModel
import com.manishsubah.freesetu.feature.pairing.match.ChooseDeviceViewModel
import com.manishsubah.freesetu.feature.pairing.match.ShowAddressViewModel
import com.manishsubah.freesetu.feature.pairing.scan.ScanCodeViewModel
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeViewModel
import com.manishsubah.freesetu.feature.settings.DeviceNameViewModel
import com.manishsubah.freesetu.feature.settings.SettingsViewModel
import com.manishsubah.freesetu.feature.transfer.FilePicker
import com.manishsubah.freesetu.feature.transfer.receive.ReceiveViewModel
import com.manishsubah.freesetu.feature.transfer.history.HistoryViewModel
import com.manishsubah.freesetu.feature.transfer.send.SendViewModel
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
        assertEquals(DeviceKind.Phone, koin.get<DeviceKind>())
        koin.get<HistoryViewModel>()
        koin.get<SendViewModel>()
        koin.get<ReceiveViewModel>()
        koin.get<ScanCodeViewModel>()
        koin.get<ChooseDeviceViewModel>()
        koin.get<ShowCodeViewModel> { parametersOf(48620) }
        koin.get<ShowAddressViewModel> { parametersOf(48620) }
        koin.get<FilePicker>()
        koin.get<DevicesViewModel>()
        koin.get<SettingsViewModel>()
        koin.get<DeviceNameViewModel>()
    }
}
