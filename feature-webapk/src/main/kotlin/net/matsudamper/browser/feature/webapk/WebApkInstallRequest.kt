package net.matsudamper.browser.feature.webapk

import android.graphics.Bitmap
import net.matsudamper.browser.data.WebAppId

/**
 * @param scope この URL で始まるリンクを APK で開けるようにする
 * @param icon 無ければブラウザ本体のアイコンを使う
 */
data class WebApkInstallRequest(
    val webAppId: WebAppId,
    val label: String,
    val launchUri: String,
    val scope: String,
    val icon: Bitmap?,
)

sealed interface WebApkInstallResult {
    data object Installed : WebApkInstallResult
    data object Aborted : WebApkInstallResult
    data class Failed(val message: String?) : WebApkInstallResult
}
