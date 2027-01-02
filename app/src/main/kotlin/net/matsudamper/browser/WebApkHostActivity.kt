package net.matsudamper.browser

import android.content.Intent
import android.os.Bundle
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.feature.webapk.InstalledWebApk
import net.matsudamper.browser.feature.webapk.WebApkManager
import net.matsudamper.browser.webapk.builder.WebApkMetadata
import org.koin.android.ext.android.inject

/** ウェブアプリごとにインストールした APK から、その APK のタスクの中で開く画面 */
class WebApkHostActivity : WebAppActivity() {
    private val webApkManager: WebApkManager by inject()
    private val visibleWebApks: VisibleWebApks by inject()
    private val webAppId: WebAppId?
        get() = (WebAppLaunchUri.parse(intent.data) as? WebAppLaunchTarget.Registered)?.webAppId

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleRequestFrom(intent)
        }
    }

    override fun onStart() {
        super.onStart()
        webAppId?.let {
            visibleWebApks.onShown(it)
            WebAppApkUpdateWorker.schedule(context = applicationContext, webAppId = it)
        }
    }

    override fun onStop() {
        webAppId?.let { visibleWebApks.onHidden(it) }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRequestFrom(intent)
    }

    override fun findInstalledWebApk(target: WebAppLaunchTarget.Registered): InstalledWebApk? {
        return webApkManager.findInstalled(target.webAppId)
    }

    private fun handleRequestFrom(intent: Intent) {
        val url = intent.getStringExtra(WebApkMetadata.EXTRA_PAGE_URL)
        if (url != null) {
            openLink(url)
        }
        if (intent.getBooleanExtra(WebApkMetadata.EXTRA_SHOW_TOOLBAR, false)) {
            showToolbar()
        }
    }
}
