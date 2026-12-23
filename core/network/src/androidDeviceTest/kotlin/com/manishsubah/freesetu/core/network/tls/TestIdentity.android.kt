package com.manishsubah.freesetu.core.network.tls

import java.util.UUID

internal actual fun newTestIdentity(): DeviceIdentity = androidKeystoreIdentity("test-${UUID.randomUUID()}")
