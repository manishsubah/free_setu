package com.manishsubah.freesetu.feature.pairing

import com.manishsubah.freesetu.feature.pairing.match.ChooseDeviceViewModel
import com.manishsubah.freesetu.feature.pairing.match.ShowAddressViewModel
import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scan.ScanCodeViewModel
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** The app must also provide a PairingHost, a MatchingHost, a MatchingGuest and a PairingDiscovery. */
val pairingModule = module {
    viewModelOf(::ShowCodeViewModel)
    viewModelOf(::ShowAddressViewModel)
    viewModelOf(::ChooseDeviceViewModel)
}

/** Only for devices with a camera. The app must also provide a PairingGuest and a [CodeScanner]. */
val scanModule = module {
    viewModelOf(::ScanCodeViewModel)
}
