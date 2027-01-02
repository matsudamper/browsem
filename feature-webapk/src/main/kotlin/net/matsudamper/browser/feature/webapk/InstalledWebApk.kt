package net.matsudamper.browser.feature.webapk

/**
 * @param display 表示方法を書き込む前に作った APK では null
 */
data class InstalledWebApk(
    val packageName: String,
    val label: String,
    val launchUri: String?,
    val scope: String?,
    val display: WebApkDisplay?,
    internal val shortcutsJson: String?,
    internal val shareTargetJson: String?,
    internal val contentHash: String?,
)
