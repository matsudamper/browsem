package net.matsudamper.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.data.WebAppRepository
import net.matsudamper.browser.feature.webapk.WebApkInstallResult
import net.matsudamper.browser.feature.webapk.WebApkManager

/** ウェブアプリの登録・ショートカット・APK の名前を揃えて変える */
internal class WebAppRenamer(
    private val webAppRepository: WebAppRepository,
    private val webAppShortcutManager: WebAppShortcutManager,
    private val webApkManager: WebApkManager,
) {
    /**
     * APK の更新はユーザーが断れるため、登録名は APK を更新できたときだけ変える。
     * 更新の確認を待つ間に別の変更が進むこともあるため、確認が終わったらショートカットをその時点の登録名に揃える。
     * @return 変更できなかったら false
     */
    suspend fun rename(webAppId: WebAppId, title: String): Boolean {
        if (!updateShortcutLabel(webAppId, title)) return false
        val isApkUpdated = updateInstalledWebApkLabel(webAppId, title)
        if (isApkUpdated) {
            webAppRepository.renameWebApp(webAppId, title)
        }
        val registeredTitle = webAppRepository.getWebApp(webAppId)?.title
        if (registeredTitle != null) {
            updateShortcutLabel(webAppId, registeredTitle)
        }
        return isApkUpdated
    }

    private suspend fun updateShortcutLabel(webAppId: WebAppId, label: String): Boolean {
        return withContext(Dispatchers.IO) { webAppShortcutManager.updateLabel(webAppId = webAppId, label = label) }
    }

    /** @return APK がインストールされているのに更新できなければ false */
    private suspend fun updateInstalledWebApkLabel(webAppId: WebAppId, label: String): Boolean {
        val installedWebApk = withContext(Dispatchers.IO) { webApkManager.findInstalled(webAppId) }
        return installedWebApk == null || webApkManager.updateLabel(installedWebApk, label) is WebApkInstallResult.Installed
    }
}
