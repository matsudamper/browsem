package net.matsudamper.browser.webapk.shell

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import net.matsudamper.browser.webapk.builder.WebApkMetadata

/**
 * ブラウザ本体のウェブアプリ画面を開くだけの Activity。
 *
 * FLAG_ACTIVITY_NEW_TASK を付けず、この APK のタスクの中に本体の画面を積む。
 * 別タスクで開くと、分割画面で選んだときに分割の外で開いたり、最近使ったアプリが本体の扱いになったりする。
 */
class WebApkLaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pageUrl = intent.dataString
        val opensSettings = intent.action == WebApkMetadata.ACTION_OPEN_SETTINGS
        if (pageUrl == null && !opensSettings && !isTaskRoot) {
            // 開いているアプリの上に起動されただけなので、表示中の画面をそのまま見せる
            finish()
            return
        }
        WebApkShortcutPublisher(this).publishIfMissing()
        val hostIntent = if (opensSettings) createSettingsIntent() else createHostIntent(pageUrl)
        try {
            startActivity(hostIntent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "ブラウザがインストールされていません", Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun createHostIntent(pageUrl: String?): Intent {
        return Intent(Intent.ACTION_VIEW, Uri.parse(readMetadata(WebApkMetadata.LAUNCH_URI)))
            .setClassName(
                readMetadata(WebApkMetadata.HOST_PACKAGE),
                readMetadata(WebApkMetadata.HOST_ACTIVITY),
            )
            .putExtra(WebApkMetadata.EXTRA_PAGE_URL, pageUrl)
            // 開いている本体の画面があれば、重ねずにその画面へリンクを渡す
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    private fun createSettingsIntent(): Intent {
        return Intent(WebApkMetadata.ACTION_OPEN_SETTINGS, Uri.parse(readMetadata(WebApkMetadata.LAUNCH_URI)))
            .setPackage(readMetadata(WebApkMetadata.HOST_PACKAGE))
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
