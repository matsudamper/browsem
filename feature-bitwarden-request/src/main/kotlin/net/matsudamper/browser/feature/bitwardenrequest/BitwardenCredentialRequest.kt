package net.matsudamper.browser.feature.bitwardenrequest

import org.json.JSONObject

/**
 * ページからのログイン情報の要求。応答は最初の 1 回だけ有効。
 *
 * @property siteOrigin 候補の絞り込みに使うサイト。例: `https://example.com`
 */
class BitwardenCredentialRequest(
    val siteOrigin: String,
    private val onRespond: (String) -> Unit,
) {
    private var responded = false
    private var onFillResult: ((filled: Boolean) -> Unit)? = null

    /** @param onResult ページの入力欄へ入力できたか。ページが既に無い場合は呼ばれない */
    fun fill(username: String, password: String, onResult: (filled: Boolean) -> Unit) {
        onFillResult = onResult
        respond(JSONObject().put("username", username).put("password", password).toString())
    }

    fun cancel() {
        respond("null")
    }

    internal fun notifyFillResult(filled: Boolean) {
        onFillResult?.invoke(filled)
        onFillResult = null
    }

    // Gecko は応答の JSONObject を拡張機能へ渡せないため、文字列にして返す
    private fun respond(json: String) {
        if (responded) return
        responded = true
        onRespond(json)
    }
}

private val HTTP_ORIGIN_REGEX = Regex("""^(https?)://(?:[^/?#@]*@)?(\[[^\]]+]|[^/?#:@]+)(?=[:/?#]|$)""")

/** Android の自動入力はスキームとホスト名しか扱わないため、ポート番号以降を落とす */
internal fun String.toCredentialSiteOrigin(): String? {
    val match = HTTP_ORIGIN_REGEX.find(this) ?: return null
    val (scheme, host) = match.destructured
    return "$scheme://$host"
}
