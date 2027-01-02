package net.matsudamper.browser

import android.content.pm.ActivityInfo
import android.graphics.Color
import net.matsudamper.browser.feature.webapk.WebApkDisplay
import net.matsudamper.browser.feature.webapk.WebApkDisplayMode
import org.json.JSONObject

internal fun parseManifestDisplay(manifest: JSONObject): WebApkDisplay {
    return WebApkDisplay(
        mode = when (manifest.optString("display").lowercase()) {
            "fullscreen" -> WebApkDisplayMode.FULLSCREEN
            "standalone" -> WebApkDisplayMode.STANDALONE
            else -> WebApkDisplayMode.BROWSER
        },
        orientation = manifest.optString("orientation").lowercase().takeIf { it.isNotBlank() },
        backgroundColor = parseManifestColor(manifest.optString("background_color")),
    )
}

/** 起動画面は透過できないため、不透明な色にする */
private fun parseManifestColor(value: String): Int? {
    val color = value.trim()
    val hexDigits = color.removePrefix("#")
    val normalized = when {
        !color.startsWith("#") -> color
        hexDigits.length == 3 -> hexDigits.map { "$it$it" }.joinToString(separator = "", prefix = "#")
        hexDigits.length == 6 -> color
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
