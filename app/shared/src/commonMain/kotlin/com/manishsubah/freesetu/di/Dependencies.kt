package com.manishsubah.freesetu.di

import org.koin.core.context.startKoin
import org.koin.core.module.Module

/** Call once when the app starts, before the first screen. */
fun startDependencies() {
    startKoin { modules(platformModules()) }
}

/** The only place that decides which real class is behind each interface. */
internal expect fun platformModules(): List<Module>
