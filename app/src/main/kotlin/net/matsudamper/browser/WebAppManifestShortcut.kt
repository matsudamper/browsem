package net.matsudamper.browser

import org.json.JSONObject

/** @param json アイコンを読み取るための、マニフェストに書かれたままのショートカット */
internal data class WebAppManifestShortcut(
    val name: String,
    val url: String,
    val json: JSONObject,
)

// ランチャーが表示する数に合わせる
private const val MAX_SHORTCUT_COUNT = 4

internal fun parseManifestShortcuts(
    manifest: JSONObject,
    manifestUrl: String,
    links: WebAppManifestLinks,
): List<WebAppManifestShortcut> {
    val shortcuts = manifest.optJSONArray("shortcuts") ?: return listOf()
    return List(shortcuts.length()) { index -> shortcuts.optJSONObject(index) }
        .filterNotNull()
        .mapNotNull { shortcut ->
            val name = shortcut.optString("short_name").ifBlank { shortcut.optString("name") }
            val url = links.resolveInScope(baseUrl = manifestUrl, url = shortcut.optString("url"))
            if (name.isBlank() || url == null) null else WebAppManifestShortcut(name = name, url = url, json = shortcut)
        }
        .distinctBy { it.url }
        .take(MAX_SHORTCUT_COUNT)
}
