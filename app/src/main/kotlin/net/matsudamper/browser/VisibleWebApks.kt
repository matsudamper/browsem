package net.matsudamper.browser

import java.util.concurrent.ConcurrentHashMap
import net.matsudamper.browser.data.WebAppId

/** 画面に表示している、APK から開いたウェブアプリ */
internal class VisibleWebApks {
    private val webAppIds = ConcurrentHashMap.newKeySet<WebAppId>()

    fun onShown(webAppId: WebAppId) {
        webAppIds.add(webAppId)
    }

    fun onHidden(webAppId: WebAppId) {
        webAppIds.remove(webAppId)
    }

    fun isVisible(webAppId: WebAppId): Boolean = webAppId in webAppIds
}
