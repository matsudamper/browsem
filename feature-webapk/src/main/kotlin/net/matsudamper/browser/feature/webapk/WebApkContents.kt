package net.matsudamper.browser.feature.webapk

/**
 * サイトの指定をもとに決まる、APK の中身。
 *
 * @param scope この URL で始まるリンクを APK で開けるようにする
 * @param icon 無ければブラウザ本体のアイコンを使う
 * @param shareTarget 共有を受け取らなければ null
 */
data class WebApkContents(
    val launchUri: String,
    val scope: String,
    val icon: WebApkIcon?,
    val shortcuts: List<WebApkShortcut>,
    val shareTarget: WebApkShareTarget?,
    val display: WebApkDisplay,
)
