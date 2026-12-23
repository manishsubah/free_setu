package com.manishsubah.freesetu.core.network

import com.manishsubah.freesetu.core.domain.TransportSecurity

actual fun createTransportSecurity(): TransportSecurity = UnavailableTransportSecurity

// iPhone transfers are planned after version 1, so this reports no support instead of guessing.
private object UnavailableTransportSecurity : TransportSecurity {
    override val supportsTls13: Boolean = false
}
