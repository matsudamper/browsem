package net.matsudamper.browser.webapk.builder

import java.security.PrivateKey
import java.security.cert.X509Certificate

class WebApkSigningIdentity(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
)
