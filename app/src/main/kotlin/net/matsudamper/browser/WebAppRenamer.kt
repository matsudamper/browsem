package net.matsudamper.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    // APK の更新確認を待つ間に次の変更を始められるため、先の変更の取り消しが後の変更を上書きしないよう 1 件ずつ行う
    private val mutex = Mutex()

    /**
     * APK の更新はユーザーが断れるため最後に行い、更新されなければ、確認なしで変えられるショートカットを元の名前に戻す。
     * @return 変更できなかったら false
     */
    suspend fun rename(webAppId: WebAppId, title: String): Boolean = mutex.withLock {
        val currentTitle = webAppRepository.getWebApp(webAppId)?.title
        if (currentTitle == null || !updateShortcutLabel(webAppId, title)) {
            false
        } else if (updateInstalledWebApkLabel(webAppId, title)) {
            webAppRepository.renameWebApp(webAppId, title)
            true
        } else {
            updateShortcutLabel(webAppId, currentTitle)
            false
        }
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
