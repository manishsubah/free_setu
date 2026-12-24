package com.manishsubah.freesetu.feature.pairing

import com.manishsubah.freesetu.feature.pairing.match.EnterAddressViewModel
import com.manishsubah.freesetu.feature.pairing.match.ShowAddressViewModel
import com.manishsubah.freesetu.feature.pairing.scan.CodeScanner
import com.manishsubah.freesetu.feature.pairing.scan.ScanCodeViewModel
import com.manishsubah.freesetu.feature.pairing.show.ShowCodeViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** For devices that wait for a phone. The app must also provide a PairingHost and a MatchingHost. */
val pairingHostModule = module {
    viewModelOf(::ShowCodeViewModel)
    viewModelOf(::ShowAddressViewModel)
}

/** For devices that connect to a laptop. The app must also provide a PairingGuest, a MatchingGuest and a [CodeScanner]. */
val pairingGuestModule = module {
    viewModelOf(::ScanCodeViewModel)
    viewModelOf(::EnterAddressViewModel)
}
