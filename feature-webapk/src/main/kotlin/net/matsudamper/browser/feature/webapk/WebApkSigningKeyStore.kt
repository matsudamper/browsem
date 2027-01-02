package net.matsudamper.browser.feature.webapk

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.security.auth.x500.X500Principal
import net.matsudamper.browser.webapk.builder.WebApkSigningIdentity

/**
 * APK の署名鍵。端末ごとに作り、Android Keystore の外へは出さない。
 * インストール済みの APK は同じ鍵で署名しないと更新できないため、一度作った鍵を使い続ける。
 */
internal object WebApkSigningKeyStore {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "webapk_signing"

    @Synchronized
    fun getOrCreate(): WebApkSigningIdentity {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        if (!keyStore.containsAlias(ALIAS)) generate()
        return WebApkSigningIdentity(
            privateKey = keyStore.getKey(ALIAS, null) as PrivateKey,
            certificate = keyStore.getCertificate(ALIAS) as X509Certificate,
        )
    }

    private fun generate() {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER).apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setCertificateSubject(X500Principal("CN=browsem WebAPK"))
                    .build(),
            )
        }.generateKeyPair()
    }
}
