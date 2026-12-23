package com.manishsubah.freesetu.feature.settings

import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** The app must also provide an OwnKey. */
val settingsModule = module { viewModelOf(::SettingsViewModel) }
