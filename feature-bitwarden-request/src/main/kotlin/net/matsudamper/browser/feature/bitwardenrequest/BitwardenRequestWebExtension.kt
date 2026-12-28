package net.matsudamper.browser.feature.bitwardenrequest

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/**
 * 拡張機能のアイコンから、表示中のサイトのログイン情報を Bitwarden へ要求するビルトイン WebExtension。
 * Gecko がフォームを自動入力の対象として扱わないページでも、アプリの画面を経由して候補を出せるようにする。
 */
class BitwardenRequestWebExtension {
    private var extension: WebExtension? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = ConcurrentHashMap<GeckoSession, Listener>()
    private val activeRequests = ConcurrentHashMap<GeckoSession, BitwardenCredentialRequest>()

    fun interface Listener {
        fun onCredentialRequested(request: BitwardenCredentialRequest)
    }

    fun install(runtime: GeckoRuntime) {
        runtime.webExtensionController
            .ensureBuiltIn(EXTENSION_URI, EXTENSION_ID)
            .accept(
                { installed ->
                    if (installed == null) return@accept
                    extension = installed
                    listeners.keys.forEach { session -> attachMessageDelegate(session, installed) }
                },
                { error -> Log.e(TAG, "インストール失敗", error) },
            )
    }

    fun registerSession(session: GeckoSession, listener: Listener) {
        listeners[session] = listener
        val extension = extension ?: return
        attachMessageDelegate(session, extension)
    }

    fun unregisterSession(session: GeckoSession) {
        listeners.remove(session)
        activeRequests.remove(session)
        val extension = extension ?: return
        session.webExtensionController.setMessageDelegate(extension, null, NATIVE_APP_ID)
    }

    private fun attachMessageDelegate(session: GeckoSession, extension: WebExtension) {
        session.webExtensionController.setMessageDelegate(
            extension,
            object : WebExtension.MessageDelegate {
                override fun onMessage(
                    nativeApp: String,
                    message: Any,
                    sender: WebExtension.MessageSender,
                ): GeckoResult<Any>? {
                    // iframe の URL で候補を絞ると、画面に見えているサイトと別のサイトの情報を出してしまう
                    if (!sender.isTopLevel) return null
                    val json = message as? JSONObject ?: return null
                    return when (json.optString("action")) {
                        "request" -> requestCredential(session, sender.url)

                        "fillResult" -> {
                            val result = when (json.optString("result")) {
                                "filled" -> BitwardenCredentialRequest.FillResult.FILLED
                                "usernameOnly" -> BitwardenCredentialRequest.FillResult.USERNAME_ONLY
                                else -> BitwardenCredentialRequest.FillResult.NOT_FILLED
                            }
                            mainHandler.post { activeRequests.remove(session)?.notifyFillResult(result) }
                            null
                        }

                        else -> null
                    }
                }
            },
            NATIVE_APP_ID,
        )
    }

    private fun requestCredential(session: GeckoSession, pageUrl: String): GeckoResult<Any>? {
        val siteOrigin = pageUrl.toCredentialSiteOrigin() ?: return null
        val result = GeckoResult<Any>()
        val request = BitwardenCredentialRequest(
            siteOrigin = siteOrigin,
            onRespond = result::complete,
        )
        mainHandler.post {
            val listener = listeners[session]
            if (listener == null) {
                request.cancel()
            } else {
                activeRequests[session] = request
                listener.onCredentialRequested(request)
            }
        }
        return result
    }

    companion object {
        const val EXTENSION_ID = "bitwarden-request@browsem"
        private const val TAG = "BitwardenRequestExt"
        private const val NATIVE_APP_ID = "bitwardenRequest"
        private const val EXTENSION_URI =
            "resource://android/assets/web_extensions/bitwarden_request/"
    }
}
