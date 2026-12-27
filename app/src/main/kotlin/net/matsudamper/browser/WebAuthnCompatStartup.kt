package net.matsudamper.browser

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import net.matsudamper.browser.feature.webauthncompat.WebAuthnCompatWebExtension
import org.mozilla.geckoview.GeckoRuntime

private const val MAX_WEBAUTHN_COMPAT_STARTUP_RETRIES = 5
private const val WEBAUTHN_COMPAT_STARTUP_RETRY_DELAY_MS = 1200L
private const val TAG = "WebAuthnCompatStartup"

internal class WebAuthnCompatStartup(
    private val webAuthnCompatWebExtension: WebAuthnCompatWebExtension,
    private val runtime: GeckoRuntime,
) {
    /**
     * WebAuthn 互換拡張へ保存済み設定が反映されるまで待つ。ページを生成する前に呼ぶこと。
     * 永続的に失敗した場合は MainActivity と同様、規定回数の再試行後に拡張なしで起動を継続する。
     */
    suspend fun awaitReady() {
        var result = webAuthnCompatWebExtension.install(runtime)
        repeat(MAX_WEBAUTHN_COMPAT_STARTUP_RETRIES) { attempt ->
            try {
                result.awaitGecko()
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val retryCount = attempt + 1
                Log.e(
                    TAG,
                    "WebAuthn 互換設定の反映に失敗: $retryCount/$MAX_WEBAUTHN_COMPAT_STARTUP_RETRIES",
                    error,
                )
                if (retryCount >= MAX_WEBAUTHN_COMPAT_STARTUP_RETRIES) {
                    Log.e(TAG, "WebAuthn 互換設定の再試行を終了。拡張なしで起動する")
                    return
                }
                delay(WEBAUTHN_COMPAT_STARTUP_RETRY_DELAY_MS)
                result = webAuthnCompatWebExtension.retryInstall(runtime)
            }
        }
    }
}
