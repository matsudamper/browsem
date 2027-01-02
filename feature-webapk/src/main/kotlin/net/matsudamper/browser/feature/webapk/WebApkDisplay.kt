package net.matsudamper.browser.feature.webapk

/**
 * @param orientation Web App Manifest の orientation の値。指定が無ければ null
 * @param backgroundColor 起動画面の背景色。指定が無ければ null
 */
data class WebApkDisplay(
    val mode: WebApkDisplayMode,
    val orientation: String?,
    val backgroundColor: Int?,
)

enum class WebApkDisplayMode {
    /** アドレスバーを表示する */
    BROWSER,

    /** アドレスバーを隠す */
    STANDALONE,

    /** アドレスバーとシステムバーを隠す */
    FULLSCREEN,
}
