package net.matsudamper.browser.feature.webapk

import net.matsudamper.browser.data.WebAppId

/**
 * @param scope この URL で始まるリンクを APK で開けるようにする
 * @param icon 無ければブラウザ本体のアイコンを使う
 * @param shareTarget 共有を受け取らなければ null
 */
data class WebApkInstallRequest(
    val webAppId: WebAppId,
    val label: String,
    val launchUri: String,
    val scope: String,
    val icon: WebApkIcon?,
    val shortcuts: List<WebApkShortcut>,
    val shareTarget: WebApkShareTarget?,
)

sealed interface WebApkInstallResult {
    data object Installed : WebApkInstallResult
    data object Aborted : WebApkInstallResult
    data class Failed(val message: String?) : WebApkInstallResult
}
