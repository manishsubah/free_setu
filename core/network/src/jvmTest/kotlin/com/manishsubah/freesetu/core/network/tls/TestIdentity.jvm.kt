package com.manishsubah.freesetu.core.network.tls

internal actual fun newTestIdentity(): DeviceIdentity = createSelfSignedIdentity()
