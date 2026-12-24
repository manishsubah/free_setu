package com.manishsubah.freesetu.feature.pairing

import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scan.ScanCodeViewModel
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** For devices that show the QR code. The app must also provide a PairingHost. */
val showCodeModule = module { viewModelOf(::ShowCodeViewModel) }

/** For devices that scan the QR code. The app must also provide a PairingGuest and a [CodeScanner]. */
val scanCodeModule = module { viewModelOf(::ScanCodeViewModel) }
