package com.manishsubah.freesetu.core.network.tls

import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager

private const val ALIAS = "device"

/**
 * Always presents this device's one identity.
 *
 * It holds the key directly because an Android Keystore key cannot be copied into another key store.
 */
internal class DeviceKeyManager(private val identity: DeviceIdentity) : X509ExtendedKeyManager() {

    private val keyType = identity.privateKey.algorithm

    override fun chooseClientAlias(keyTypes: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) =
        aliasFor(keyTypes)

    override fun chooseEngineClientAlias(keyTypes: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) =
        aliasFor(keyTypes)

    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) =
        aliasFor(arrayOf(keyType))

    override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) =
        aliasFor(arrayOf(keyType))

    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) =
        aliasFor(arrayOf(keyType))?.let { arrayOf(it) }

    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) =
        aliasFor(arrayOf(keyType))?.let { arrayOf(it) }

    override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
        if (alias == ALIAS) arrayOf(identity.certificate) else null

    override fun getPrivateKey(alias: String?): PrivateKey? =
        if (alias == ALIAS) identity.privateKey else null

    private fun aliasFor(keyTypes: Array<out String?>?): String? =
        if (keyTypes != null && keyType in keyTypes) ALIAS else null
}
