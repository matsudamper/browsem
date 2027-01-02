package net.matsudamper.browser.feature.webapk

import net.matsudamper.browser.webapk.builder.WebApkManifestValues
import org.json.JSONArray
import org.json.JSONObject

/** APK のマニフェストへ書き込む JSON を扱う */
internal object WebApkManifestValueEncoder {
    fun encodeShortcuts(shortcuts: List<WebApkShortcut>): String {
        val json = JSONArray()
        shortcuts.forEach { shortcut ->
            json.put(
                JSONObject()
                    .put(WebApkManifestValues.SHORTCUT_NAME, shortcut.name)
                    .put(WebApkManifestValues.SHORTCUT_URL, shortcut.url),
            )
        }
        return json.toString()
    }

    /** @return 共有を受け取らなければ空文字 */
    fun encodeShareTarget(shareTarget: WebApkShareTarget?): String {
        return if (shareTarget == null) {
            ""
        } else {
            // 値が null のキーは JSONObject が書き込まない
            JSONObject()
                .put(WebApkManifestValues.SHARE_ACTION, shareTarget.action)
                .put(WebApkManifestValues.SHARE_TITLE_PARAM, shareTarget.titleParam)
                .put(WebApkManifestValues.SHARE_TEXT_PARAM, shareTarget.textParam)
                .put(WebApkManifestValues.SHARE_URL_PARAM, shareTarget.urlParam)
                .toString()
        }
    }

    fun encodeDisplay(display: WebApkDisplay): String {
        val mode = when (display.mode) {
            WebApkDisplayMode.BROWSER -> WebApkManifestValues.DISPLAY_MODE_BROWSER
            WebApkDisplayMode.STANDALONE -> WebApkManifestValues.DISPLAY_MODE_STANDALONE
            WebApkDisplayMode.FULLSCREEN -> WebApkManifestValues.DISPLAY_MODE_FULLSCREEN
        }
        return JSONObject()
            .put(WebApkManifestValues.DISPLAY_MODE, mode)
            .put(WebApkManifestValues.DISPLAY_ORIENTATION, display.orientation)
            .put(WebApkManifestValues.DISPLAY_BACKGROUND_COLOR, display.backgroundColor)
            .toString()
    }

    fun decodeDisplay(displayJson: String): WebApkDisplay {
        val json = JSONObject(displayJson)
        return WebApkDisplay(
            mode = when (json.optString(WebApkManifestValues.DISPLAY_MODE)) {
                WebApkManifestValues.DISPLAY_MODE_STANDALONE -> WebApkDisplayMode.STANDALONE
                WebApkManifestValues.DISPLAY_MODE_FULLSCREEN -> WebApkDisplayMode.FULLSCREEN
                else -> WebApkDisplayMode.BROWSER
            },
            orientation = json.optString(WebApkManifestValues.DISPLAY_ORIENTATION).takeIf { it.isNotEmpty() },
            backgroundColor = if (json.has(WebApkManifestValues.DISPLAY_BACKGROUND_COLOR)) {
                json.getInt(WebApkManifestValues.DISPLAY_BACKGROUND_COLOR)
            } else {
                null
            },
        )
    }
}
