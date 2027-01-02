package net.matsudamper.browser.webapk.builder

/** 生成した APK のマニフェストに書き込む meta-data と、本体へ渡す extra の名前 */
object WebApkMetadata {
    const val HOST_PACKAGE = "net.matsudamper.browser.webapk.HOST_PACKAGE"
    const val HOST_ACTIVITY = "net.matsudamper.browser.webapk.HOST_ACTIVITY"
    const val LAUNCH_URI = "net.matsudamper.browser.webapk.LAUNCH_URI"
    const val SCOPE = "net.matsudamper.browser.webapk.SCOPE"

    /** 長押しメニューの JSON 配列 */
    const val SHORTCUTS = "net.matsudamper.browser.webapk.SHORTCUTS"

    /** 対応アドレスのリンクから開いたとき、APK が本体の Activity へ渡す URL */
    const val EXTRA_PAGE_URL = "net.matsudamper.browser.webapk.PAGE_URL"
}
