package net.matsudamper.browser.webapk.shell

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * 対応アドレスのリンクを受け取り、このアプリのタスクで開き直す。
 * リンクを開いたアプリのタスクの中で起動されることがあるため、タスクを移してから本体の画面を開く。
 */
class WebApkLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(this, WebApkLaunchActivity::class.java)
                .setData(intent.data)
                // CLEAR_TOP が無いと、同じ URL を開いたときに既存のタスクが前面に出るだけでリンクが渡らない
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        finish()
    }
}
