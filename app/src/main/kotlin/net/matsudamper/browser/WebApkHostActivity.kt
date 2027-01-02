package net.matsudamper.browser

import android.content.Intent
import android.os.Bundle
import net.matsudamper.browser.webapk.builder.WebApkMetadata

/** ウェブアプリごとにインストールした APK から、その APK のタスクの中で開く画面 */
class WebApkHostActivity : WebAppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            openLinkFrom(intent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openLinkFrom(intent)
    }

    private fun openLinkFrom(intent: Intent) {
        val url = intent.getStringExtra(WebApkMetadata.EXTRA_PAGE_URL)
        if (url != null) {
            openLink(url)
        }
    }
}
