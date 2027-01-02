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
}
