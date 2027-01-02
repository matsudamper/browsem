package net.matsudamper.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.data.WebAppRepository
import net.matsudamper.browser.feature.webapk.InstalledWebApk
import net.matsudamper.browser.feature.webapk.WebApkContents
import net.matsudamper.browser.feature.webapk.WebApkIcon
import net.matsudamper.browser.feature.webapk.WebApkManager

/** インストール済みの APK に、サイト側の変更を反映する。名前と開始ページは利用者が登録したものを保つ */
internal class WebAppApkUpdater(
    private val webApkManager: WebApkManager,
    private val webAppRepository: WebAppRepository,
    private val visibleWebApks: VisibleWebApks,
) {
    /**
     * APK を更新すると表示中の画面が閉じることがあるため、表示している間は更新しない。
     * @return 表示中のため更新しなかったら false
     */
    suspend fun update(webAppId: WebAppId): Boolean {
        if (visibleWebApks.isVisible(webAppId)) return false
        val update = findUpdate(webAppId)
        if (update != null) {
            // サイトからの取得や APK の作成の間に開かれることがある
            webApkManager.updateContents(
                installed = update.installed,
                contents = update.contents,
                canReplace = { !visibleWebApks.isVisible(webAppId) },
            )
        }
        return !visibleWebApks.isVisible(webAppId)
    }

    /** @return 更新に必要な情報が揃わなければ null */
    private suspend fun findUpdate(webAppId: WebAppId): Update? {
        val installed = withContext(Dispatchers.IO) { webApkManager.findInstalled(webAppId) } ?: return null
        val webApp = webAppRepository.getWebApp(webAppId) ?: return null
        val launchUri = installed.launchUri ?: return null
        if (ExternalInitialUrlPolicy.sanitize(webApp.startUrl) == null) return null
        val manifest = HomeScreenIconFetcher.fetchManifest(pageUrl = webApp.startUrl, webAppManifestJson = null)
        // 一時的な失敗で、今のアイコンや設定を失わないようにする
        if (!manifest.isComplete) return null
        val icon = fetchIcon(pageUrl = webApp.startUrl, manifest = manifest) ?: return null
        return Update(
            installed = installed,
            contents = WebApkContents(
                launchUri = launchUri,
                scope = manifest.links.scope,
                icon = icon,
                shortcuts = manifest.shortcuts,
                shareTarget = manifest.shareTarget,
                // サイトのマニフェストからは読み取れない書き方の色がある
                display = manifest.display.copy(
                    backgroundColor = manifest.display.backgroundColor ?: installed.display?.backgroundColor,
                ),
            ),
        )
    }

    /** サイトがアイコンを指定していれば、取得に失敗しても favicon などで代用しない */
    private suspend fun fetchIcon(pageUrl: String, manifest: WebAppManifestInfo): WebApkIcon? {
        return if (manifest.maskableIcon != null) {
            WebApkIcon(bitmap = manifest.maskableIcon, isMaskable = true)
        } else {
            val bitmap = if (manifest.iconUrls.isEmpty()) {
                fetchAddToHomeScreenIcon(pageUrl = pageUrl)
            } else {
                HomeScreenIconFetcher.fetchFirstIcon(manifest.iconUrls)
            }
            bitmap?.let { WebApkIcon(bitmap = it, isMaskable = false) }
        }
    }

    private class Update(
        val installed: InstalledWebApk,
        val contents: WebApkContents,
    )
}
