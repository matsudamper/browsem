package net.matsudamper.browser.webapk.shell

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * このアプリのタスクでページを開く Intent。
 * 他のアプリのタスクの中で起動された画面からも、タスクを移して開けるようにする。
 */
internal fun createOpenPageIntent(context: Context, pageUrl: Uri?): Intent {
    return Intent(Intent.ACTION_VIEW, pageUrl, context, WebApkLaunchActivity::class.java)
        // CLEAR_TOP が無いと、同じ URL を開いたときに既存のタスクが前面に出るだけで URL が渡らない
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}
