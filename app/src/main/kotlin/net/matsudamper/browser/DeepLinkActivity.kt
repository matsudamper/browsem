package net.matsudamper.browser

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.browser.customtabs.CustomTabsSessionToken

class DeepLinkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val forwardedExtras = readableExtras(intent)
        val targetActivity = if (forwardedExtras != null && isCustomTabLaunch(intent, forwardedExtras)) {
            CustomTabActivity::class.java
        } else {
            MainActivity::class.java
        }
        startActivity(
            Intent(this, targetActivity).apply {
                action = intent.action
                data = intent.data
                if (forwardedExtras != null) {
                    putExtras(forwardedExtras)
                }
            },
        )
        finish()
    }

    /**
     * Android 12 以前は extras を読むと全ての値が復元され、他アプリ独自の Parcelable や
     * Serializable が含まれていると例外になる。URL は開けるよう、読めない extras は無いものとして扱う。
     */
    private fun readableExtras(intent: Intent): Bundle? {
        return try {
            intent.extras?.takeUnless { it.isEmpty }
        } catch (e: RuntimeException) {
            Log.w("DeepLinkActivity", "extras を読めないため破棄する", e)
            null
        }
    }

    private fun isCustomTabLaunch(intent: Intent, extras: Bundle): Boolean {
        if (intent.action != Intent.ACTION_VIEW) return false
        if (CustomTabsSessionToken.getSessionTokenFromIntent(intent) != null) {
            return true
        }
        return extras.containsKey(EXTRA_CUSTOM_TABS_SESSION) ||
            extras.containsKey(EXTRA_CUSTOM_TABS_SESSION_ID)
    }

    companion object {
        private const val EXTRA_CUSTOM_TABS_SESSION = "android.support.customtabs.extra.SESSION"
        private const val EXTRA_CUSTOM_TABS_SESSION_ID = "androidx.browser.customtabs.extra.SESSION_ID"
    }
}
