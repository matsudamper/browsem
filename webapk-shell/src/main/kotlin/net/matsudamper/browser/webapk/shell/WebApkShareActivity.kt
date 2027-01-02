package net.matsudamper.browser.webapk.shell

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import net.matsudamper.browser.webapk.builder.WebApkManifestValues
import net.matsudamper.browser.webapk.builder.WebApkMetadata
import org.json.JSONObject

/** 共有されたテキストを、サイトが指定したページのクエリに載せて開く */
class WebApkShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shareTarget = readMetadata(WebApkMetadata.SHARE_TARGET)
        if (shareTarget.isNotEmpty()) {
            startActivity(createOpenPageIntent(context = this, pageUrl = createPageUrl(JSONObject(shareTarget))))
        }
        finish()
    }

    private fun createPageUrl(shareTarget: JSONObject): Uri {
        val title = intent.getCharSequenceExtra(Intent.EXTRA_TITLE) ?: intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val textParam = shareTarget.optString(WebApkManifestValues.SHARE_TEXT_PARAM)
        val urlParam = shareTarget.optString(WebApkManifestValues.SHARE_URL_PARAM)
        val builder = Uri.parse(shareTarget.getString(WebApkManifestValues.SHARE_ACTION)).buildUpon().clearQuery()
        builder.appendIfPresent(shareTarget.optString(WebApkManifestValues.SHARE_TITLE_PARAM), title?.toString())
        // Android では URL も本文として共有されるため、本文を受け取らないサイトにだけ URL として渡す
        builder.appendIfPresent(textParam.ifEmpty { urlParam }, text)
        return builder.build()
    }

    private fun Uri.Builder.appendIfPresent(name: String, value: String?) {
        if (name.isNotEmpty() && !value.isNullOrEmpty()) {
            appendQueryParameter(name, value)
        }
    }
}
