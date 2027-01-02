package net.matsudamper.browser.webapk.builder

/**
 * @param hostPackageName 起動時に開くブラウザ本体のパッケージ名
 * @param hostActivityName 起動時に開くブラウザ本体の Activity のクラス名
 * @param launchUri 本体の Activity へ渡す data
 * @param iconForegroundPng アダプティブアイコンの前景にする PNG
 */
class WebApkSpec(
    val packageName: String,
    val label: String,
    val hostPackageName: String,
    val hostActivityName: String,
    val launchUri: String,
    val iconForegroundPng: ByteArray,
)
