package net.matsudamper.browser.feature.webapk

/**
 * そのまま APK へ書き込める形にした [WebApkContents]
 *
 * @param contentHash サイトの指定と雛形から決まるハッシュ。変わっていなければ APK を作り直さなくてよい
 */
internal class EncodedWebApkContents(
    val launchUri: String,
    val scope: String,
    val iconForegroundPng: ByteArray,
    val shortcutsJson: String,
    val shareTargetJson: String,
    val display: WebApkDisplay,
    val assets: Map<String, ByteArray>,
    val contentHash: String,
)
