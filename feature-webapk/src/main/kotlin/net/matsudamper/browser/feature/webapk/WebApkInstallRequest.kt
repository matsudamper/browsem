package net.matsudamper.browser.feature.webapk

import net.matsudamper.browser.data.WebAppId

data class WebApkInstallRequest(
    val webAppId: WebAppId,
    val label: String,
    val contents: WebApkContents,
)

sealed interface WebApkInstallResult {
    data object Installed : WebApkInstallResult
    data object Aborted : WebApkInstallResult
    data class Failed(val message: String?) : WebApkInstallResult
}
