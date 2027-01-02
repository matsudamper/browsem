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
        val shortcuts = readShortcuts()
        shortcutManager.setDynamicShortcuts(
            List(shortcuts.length()) { index -> createShortcut(shortcuts.getJSONObject(index), index) },
        )
    }

    /** インストール直後の登録ができなかった場合に備え、起動時に登録する */
    fun publishIfMissing() {
        if (readShortcuts().length() > 0 && shortcutManager.dynamicShortcuts.isEmpty()) {
            publish()
        }
    }

    private fun readShortcuts(): JSONArray = JSONArray(context.readMetadata(WebApkMetadata.SHORTCUTS))

    private fun createShortcut(shortcut: JSONObject, index: Int): ShortcutInfo {
        val url = shortcut.getString(WebApkManifestValues.SHORTCUT_URL)
        return ShortcutInfo.Builder(context, url)
            .setShortLabel(shortcut.getString(WebApkManifestValues.SHORTCUT_NAME))
            .setIcon(readIcon(index))
            .setIntent(createOpenPageIntent(context = context, pageUrl = Uri.parse(url)))
            .setRank(index)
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
}
