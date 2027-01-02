package net.matsudamper.browser.webapk.shell

import android.app.Activity
import android.os.Bundle

/** 対応アドレスのリンクを受け取り、このアプリのタスクで開く */
class WebApkLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(createOpenPageIntent(context = this, pageUrl = intent.data))
        finish()
    }
}
