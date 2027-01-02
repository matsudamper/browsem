package net.matsudamper.browser.webapk.builder

/** 生成した APK のマニフェストに書き込む meta-data と、本体へ渡す extra の名前 */
object WebApkMetadata {
    const val HOST_PACKAGE = "net.matsudamper.browser.webapk.HOST_PACKAGE"
    const val HOST_ACTIVITY = "net.matsudamper.browser.webapk.HOST_ACTIVITY"
    const val LAUNCH_URI = "net.matsudamper.browser.webapk.LAUNCH_URI"
    const val SCOPE = "net.matsudamper.browser.webapk.SCOPE"

    /** 長押しメニューの JSON 配列 */
    const val SHORTCUTS = "net.matsudamper.browser.webapk.SHORTCUTS"

    /** 共有を受け取るページの JSON。受け取らなければ空文字 */
    const val SHARE_TARGET = "net.matsudamper.browser.webapk.SHARE_TARGET"

    /** 表示方法の JSON */
    const val DISPLAY = "net.matsudamper.browser.webapk.DISPLAY"

    /** APK の中身が変わったかを比べるためのハッシュ */
    const val CONTENT_HASH = "net.matsudamper.browser.webapk.CONTENT_HASH"

    /** APK が本体に、ウェブアプリの設定画面を開かせる action。data は [LAUNCH_URI] の値 */
    const val ACTION_OPEN_SETTINGS = "net.matsudamper.browser.webapk.action.OPEN_SETTINGS"

    /** 対応アドレスのリンクから開いたとき、APK が本体の Activity へ渡す URL */
    const val EXTRA_PAGE_URL = "net.matsudamper.browser.webapk.PAGE_URL"
}
