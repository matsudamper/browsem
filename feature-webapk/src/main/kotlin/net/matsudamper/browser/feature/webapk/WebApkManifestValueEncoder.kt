package net.matsudamper.browser.feature.webapk

import net.matsudamper.browser.webapk.builder.WebApkManifestValues
import org.json.JSONArray
import org.json.JSONObject

/** APK のマニフェストへ書き込む JSON を作る。読み取るのは :webapk-shell */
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
}
