package com.manishsubah.freesetu.feature.devices

import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** The app must also provide PairedDevices. */
val devicesModule = module { viewModelOf(::DevicesViewModel) }
