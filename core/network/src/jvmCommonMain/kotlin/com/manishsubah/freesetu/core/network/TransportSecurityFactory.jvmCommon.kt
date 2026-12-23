package com.manishsubah.freesetu.core.network

import com.manishsubah.freesetu.core.domain.TransportSecurity
import javax.net.ssl.SSLContext

actual fun createTransportSecurity(): TransportSecurity = JvmTransportSecurity()

private class JvmTransportSecurity : TransportSecurity {
    override val supportsTls13: Boolean
        get() = "TLSv1.3" in SSLContext.getDefault().supportedSSLParameters.protocols
}
