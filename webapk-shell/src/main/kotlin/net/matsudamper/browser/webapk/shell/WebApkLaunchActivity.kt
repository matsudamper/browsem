package net.matsudamper.browser.webapk.shell

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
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
        val metadata = packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA).metaData
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(metadata.getString(WebApkMetadata.LAUNCH_URI)))
            .setClassName(
                metadata.getString(WebApkMetadata.HOST_PACKAGE).orEmpty(),
                metadata.getString(WebApkMetadata.HOST_ACTIVITY).orEmpty(),
            )
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "ブラウザがインストールされていません", Toast.LENGTH_LONG).show()
        }
        finish()
    }
}
