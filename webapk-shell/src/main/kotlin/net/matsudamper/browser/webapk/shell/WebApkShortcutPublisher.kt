package net.matsudamper.browser.webapk.shell

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import java.io.IOException
import net.matsudamper.browser.webapk.builder.WebApkManifestValues
import net.matsudamper.browser.webapk.builder.WebApkMetadata
import org.json.JSONArray
import org.json.JSONObject

/**
 * アイコンの長押しで表示するメニューを登録する。
 * マニフェストで宣言するショートカットは名前やアイコンをリソースで持つ必要があり、端末上で書き換えられないため、動的に登録する。
 */
internal class WebApkShortcutPublisher(private val context: Context) {
    private val shortcutManager = context.getSystemService(ShortcutManager::class.java)

    fun publish() {
        shortcutManager.setDynamicShortcuts(createShortcuts())
    }

    /** インストール直後の登録ができなかった場合に備え、起動時に登録する */
    fun publishIfMissing() {
        if (shortcutManager.dynamicShortcuts.isNotEmpty()) return
        val shortcuts = createShortcuts()
        if (shortcuts.isNotEmpty()) {
            shortcutManager.setDynamicShortcuts(shortcuts)
        }
    }

    private fun createShortcuts(): List<ShortcutInfo> {
        val siteShortcuts = JSONArray(context.readMetadata(WebApkMetadata.SHORTCUTS))
        val toolbarShortcuts = if (hidesToolbar()) listOf(createToolbarShortcut()) else listOf()
        // ランチャーは 4 つほどしか表示しないため、アドレスバーを表示する手段が押し出されないようにする
        val siteShortcutCount = minOf(siteShortcuts.length(), MAX_SHORTCUT_COUNT - toolbarShortcuts.size)
        return List(siteShortcutCount) { index -> createSiteShortcut(siteShortcuts.getJSONObject(index), index) } + toolbarShortcuts
    }

    private fun hidesToolbar(): Boolean {
        val mode = JSONObject(context.readMetadata(WebApkMetadata.DISPLAY)).optString(WebApkManifestValues.DISPLAY_MODE)
        return mode != WebApkManifestValues.DISPLAY_MODE_BROWSER
    }

    private fun createSiteShortcut(shortcut: JSONObject, index: Int): ShortcutInfo {
        val url = shortcut.getString(WebApkManifestValues.SHORTCUT_URL)
        return ShortcutInfo.Builder(context, url)
            .setShortLabel(shortcut.getString(WebApkManifestValues.SHORTCUT_NAME))
            .setIcon(readIcon(index))
            .setIntent(createOpenPageIntent(context = context, pageUrl = Uri.parse(url)))
            .setRank(index)
            .build()
    }

    private fun createToolbarShortcut(): ShortcutInfo {
        return ShortcutInfo.Builder(context, TOOLBAR_SHORTCUT_ID)
            .setShortLabel("アドレスバーを表示")
            .setIcon(Icon.createWithResource(context, context.applicationInfo.icon))
            .setIntent(
                createOpenPageIntent(context = context, pageUrl = null)
                    .setAction(WebApkLaunchActivity.ACTION_SHOW_TOOLBAR),
            )
            .setRank(MAX_SHORTCUT_COUNT)
            .build()
    }

    private fun readIcon(index: Int): Icon {
        val bitmap = try {
            context.assets.open("${WebApkManifestValues.SHORTCUT_ICON_ASSET_PREFIX}$index.png")
                .use { BitmapFactory.decodeStream(it) }
        } catch (_: IOException) {
            null
        }
        return if (bitmap == null) {
            Icon.createWithResource(context, context.applicationInfo.icon)
        } else {
            Icon.createWithAdaptiveBitmap(bitmap)
        }
    }

    private companion object {
        private const val MAX_SHORTCUT_COUNT = 4
        private const val TOOLBAR_SHORTCUT_ID = "show_toolbar"
    }
}
