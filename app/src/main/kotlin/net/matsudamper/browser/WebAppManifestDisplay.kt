package net.matsudamper.browser

import android.content.pm.ActivityInfo
import android.graphics.Color
import net.matsudamper.browser.feature.webapk.WebApkDisplay
import net.matsudamper.browser.feature.webapk.WebApkDisplayMode
import org.json.JSONObject

internal enum class ManifestHexColorFormat {
    /** サイトに置かれたままの、不透明度が末尾に付く形式 */
    CSS,

    /** GeckoView が変換した、不透明度が先頭に付く形式 */
    GECKO_VIEW,
}

internal fun parseManifestDisplay(manifest: JSONObject, hexColorFormat: ManifestHexColorFormat): WebApkDisplay {
    return WebApkDisplay(
        mode = when (manifest.optString("display").lowercase()) {
            "fullscreen" -> WebApkDisplayMode.FULLSCREEN
            "standalone" -> WebApkDisplayMode.STANDALONE
            else -> WebApkDisplayMode.BROWSER
        },
        orientation = manifest.optString("orientation").lowercase().takeIf { it.isNotBlank() },
        backgroundColor = parseManifestColor(value = manifest.optString("background_color"), hexColorFormat = hexColorFormat),
    )
}

/** 起動画面は透過できないため、不透明な色にする */
private fun parseManifestColor(value: String, hexColorFormat: ManifestHexColorFormat): Int? {
    val color = value.trim()
    val hexDigits = color.removePrefix("#")
    val normalized = when {
        !color.startsWith("#") -> color

        hexDigits.length == 3 || hexDigits.length == 4 -> {
            hexDigits.take(3).map { "$it$it" }.joinToString(separator = "", prefix = "#")
        }

        hexDigits.length == 6 -> color

        hexDigits.length == 8 -> when (hexColorFormat) {
            ManifestHexColorFormat.CSS -> "#${hexDigits.take(6)}"
            ManifestHexColorFormat.GECKO_VIEW -> "#${hexDigits.takeLast(6)}"
        }

        else -> ""
    }
    return normalized.takeIf { it.isNotEmpty() }
        ?.let { runCatching { Color.parseColor(it) }.getOrNull() }
        ?.let { it or 0xFF000000.toInt() }
}

internal fun WebApkDisplay.requestedOrientation(): Int {
    return when (orientation) {
        "portrait" -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
        "portrait-primary" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        "portrait-secondary" -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
        "landscape" -> ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        "landscape-primary" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        "landscape-secondary" -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}

/** 利用者が選んでいないときの、サイトの指定によるアドレスバーの表示 */
internal fun WebApkDisplay.showsToolbarByDefault(): Boolean = mode == WebApkDisplayMode.BROWSER
