package net.matsudamper.browser

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.data.WebAppRepository
import net.matsudamper.browser.feature.webapk.WebApkContents
import net.matsudamper.browser.feature.webapk.WebApkIcon
import net.matsudamper.browser.feature.webapk.WebApkInstallRequest
import net.matsudamper.browser.feature.webapk.WebApkInstallResult
import net.matsudamper.browser.feature.webapk.WebApkManager

/**
 * ウェブアプリの登録から APK のインストール結果の表示までを行う。
 * 画面の回転などで途中で止まらないよう、画面ではなくプロセスと同じ寿命の [applicationScope] で動かす。
 */
internal class WebAppApkInstaller(
    private val applicationContext: Context,
    private val applicationScope: CoroutineScope,
    private val webApkManager: WebApkManager,
    private val webAppRepository: WebAppRepository,
    private val webAppShortcutManager: WebAppShortcutManager,
) {
    fun install(target: AddToHomeScreenTarget.NewPage, label: String, favicon: Bitmap?) {
        if (!checkInstallable(target.url)) return
        val title = label.ifBlank { target.url }
        applicationScope.launch {
            val manifest = HomeScreenIconFetcher.fetchManifest(
                pageUrl = target.url,
                webAppManifestJson = target.webAppManifestJson,
            )
            val startUrl = manifest.links.startUrl
            val webAppId = webAppRepository.addWebApp(
                profileId = target.profileId,
                startUrl = startUrl,
                title = title,
            )
            val result = installApk(
                launchInfo = WebAppLaunchInfo(
                    webAppId = webAppId,
                    startUrl = startUrl,
                    profileId = target.profileId,
                ),
                label = title,
                manifest = manifest,
                favicon = favicon,
            )
            if (result !is WebApkInstallResult.Installed && !isPinned(webAppId)) {
                webAppRepository.deleteWebApp(webAppId)
            }
            showResult(result)
        }
    }

    /**
     * APK の名前と開始ページは登録済みのものにする。
     * @param favicon 無ければ起動ページから取得する
     */
    fun install(target: AddToHomeScreenTarget.RegisteredWebApp, favicon: Bitmap?) {
        if (!checkInstallable(target.url)) return
        applicationScope.launch {
            val icon = favicon ?: fetchAddToHomeScreenIcon(pageUrl = target.url)
            val manifest = HomeScreenIconFetcher.fetchManifest(pageUrl = target.url, webAppManifestJson = null)
            // アイコンなどの取得中に名前を変えられることがあるため、取得後に読む
            val title = webAppRepository.getWebApp(target.webAppId)?.title ?: target.title
            val result = installApk(
                launchInfo = WebAppLaunchInfo(
                    webAppId = target.webAppId,
                    startUrl = target.url,
                    profileId = target.profileId,
                ),
                label = title,
                manifest = manifest,
                favicon = icon,
            )
            showResult(result)
        }
    }

    /** about:blank などサイトではないページは、リンクの範囲を決められないためインストールさせない */
    private fun checkInstallable(url: String): Boolean {
        val isInstallable = ExternalInitialUrlPolicy.sanitize(url) != null
        if (!isInstallable) {
            showResult(WebApkInstallResult.Failed("このページはアプリにできません"))
        }
        return isInstallable
    }

    /** インストールの確認を待つ間に、一覧からホームへ追加されることがある */
    private suspend fun isPinned(webAppId: WebAppId): Boolean {
        return withContext(Dispatchers.IO) { webAppId in webAppShortcutManager.pinnedWebAppIds() }
    }

    private suspend fun installApk(
        launchInfo: WebAppLaunchInfo,
        label: String,
        manifest: WebAppManifestInfo,
        favicon: Bitmap?,
    ): WebApkInstallResult {
        val icon = if (manifest.maskableIcon != null) {
            WebApkIcon(bitmap = manifest.maskableIcon, isMaskable = true)
        } else {
            favicon?.let { WebApkIcon(bitmap = it, isMaskable = false) }
        }
        val result = webApkManager.install(
            WebApkInstallRequest(
                webAppId = launchInfo.webAppId,
                label = label,
                contents = WebApkContents(
                    launchUri = WebAppLaunchUri.create(launchInfo).toString(),
                    scope = manifest.links.scope,
                    icon = icon,
                    shortcuts = manifest.shortcuts,
                    shareTarget = manifest.shareTarget,
                    display = manifest.display,
                ),
            ),
        )
        if (result is WebApkInstallResult.Installed) {
            applyRenameDuringInstall(webAppId = launchInfo.webAppId, installedLabel = label)
        }
        return result
    }

    /** インストールの確認を待つ間に登録名を変えられていたら、APK の名前も合わせる */
    private suspend fun applyRenameDuringInstall(webAppId: WebAppId, installedLabel: String) {
        val registeredTitle = webAppRepository.getWebApp(webAppId)?.title
        if (registeredTitle == null || registeredTitle == installedLabel) return
        val installed = withContext(Dispatchers.IO) { webApkManager.findInstalled(webAppId) } ?: return
        webApkManager.updateLabel(installed = installed, label = registeredTitle)
    }

    private fun showResult(result: WebApkInstallResult) {
        val message = when (result) {
            is WebApkInstallResult.Installed -> "アプリをインストールしました"
            is WebApkInstallResult.Aborted -> null
            is WebApkInstallResult.Failed -> "アプリをインストールできませんでした: ${result.message.orEmpty()}"
        }
        if (message != null) {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
