package net.matsudamper.browser

import java.util.concurrent.ConcurrentHashMap
import net.matsudamper.browser.data.WebAppId

/** APK のタスクに表示している、ウェブアプリの画面と設定画面 */
internal class VisibleWebApks {
    private val visibleScreenCounts = ConcurrentHashMap<WebAppId, Int>()

    fun onShown(webAppId: WebAppId) {
        visibleScreenCounts.merge(webAppId, 1, Int::plus)
    }

    fun onHidden(webAppId: WebAppId) {
        visibleScreenCounts.computeIfPresent(webAppId) { _, count -> (count - 1).takeIf { it > 0 } }
    }

    fun isVisible(webAppId: WebAppId): Boolean = visibleScreenCounts.containsKey(webAppId)
}
