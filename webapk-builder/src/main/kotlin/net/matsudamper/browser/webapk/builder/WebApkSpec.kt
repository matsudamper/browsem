package net.matsudamper.browser.webapk.builder

import java.net.URI

/**
 * @param hostPackageName 起動時に開くブラウザ本体のパッケージ名
 * @param hostActivityName 起動時に開くブラウザ本体の Activity のクラス名
 * @param launchUri 本体の Activity へ渡す data
 * @param scope この URL で始まるリンクを APK で開けるようにする
 * @param iconForegroundPng アダプティブアイコンの前景にする PNG
 * @param shareTargetJson 空文字なら、共有先として表示しない
 * @param backgroundColor 起動画面の背景色。null なら端末のテーマに合わせて白か黒に近い色にする
 * @param assets APK の assets に追加するファイル。キーはファイル名
 */
class WebApkSpec(
    val packageName: String,
    val label: String,
    val hostPackageName: String,
    val hostActivityName: String,
    val launchUri: String,
    val scope: URI,
    val iconForegroundPng: ByteArray,
    val shortcutsJson: String,
    val shareTargetJson: String,
    val displayJson: String,
    val backgroundColor: Int?,
    val assets: Map<String, ByteArray>,
    val contentHash: String,
)
