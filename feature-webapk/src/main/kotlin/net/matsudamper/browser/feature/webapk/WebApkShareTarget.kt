package net.matsudamper.browser.feature.webapk

/**
 * 共有されたテキストを受け取るページ。値は [action] のクエリに載せて渡す。
 *
 * @param titleParam 件名を載せるクエリの名前。受け取らないものは null
 */
data class WebApkShareTarget(
    val action: String,
    val titleParam: String?,
    val textParam: String?,
    val urlParam: String?,
)
