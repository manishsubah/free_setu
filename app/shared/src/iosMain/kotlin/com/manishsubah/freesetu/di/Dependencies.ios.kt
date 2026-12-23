package com.manishsubah.freesetu.di

import com.manishsubah.freesetu.DeviceRole
import org.koin.core.module.Module
import org.koin.dsl.module

internal actual fun platformModules(): List<Module> = listOf(module { single { DeviceRole.Unsupported } })
