package net.matsudamper.browser.feature.webapk

/** アイコンの長押しで表示するメニュー */
data class WebApkShortcut(
    val name: String,
    val url: String,
    val icon: WebApkIcon?,
)
