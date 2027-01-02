package net.matsudamper.browser

import net.matsudamper.browser.feature.webapk.WebApkShareTarget
import org.json.JSONObject

/**
 * GeckoView には POST でページを開く手段が無いため、GET で受け取るサイトだけに対応する。
 * @return テキストの共有を受け取れなければ null
 */
internal fun parseManifestShareTarget(
    manifest: JSONObject,
    manifestUrl: String,
    links: WebAppManifestLinks,
): WebApkShareTarget? {
    val shareTarget = manifest.optJSONObject("share_target") ?: return null
    val params = shareTarget.optJSONObject("params") ?: return null
    val action = links.resolveInScope(baseUrl = manifestUrl, url = shareTarget.optString("action")) ?: return null
    val isGet = shareTarget.optString("method").ifBlank { "GET" }.equals("GET", ignoreCase = true)
    val textParam = params.optString("text").takeIf { it.isNotBlank() }
    val urlParam = params.optString("url").takeIf { it.isNotBlank() }
    return if (!isGet || (textParam == null && urlParam == null)) {
        null
    } else {
        WebApkShareTarget(
            action = action,
            titleParam = params.optString("title").takeIf { it.isNotBlank() },
            textParam = textParam,
            urlParam = urlParam,
        )
    }
}
