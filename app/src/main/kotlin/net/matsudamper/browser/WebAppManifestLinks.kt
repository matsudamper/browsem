package net.matsudamper.browser

import java.net.URI
import java.net.URL
import org.json.JSONObject

/**
 * Web App Manifest が指定する開始ページと、アプリとして扱う URL の範囲。
 *
 * @param scope この URL で始まるものを範囲とする
 */
internal data class WebAppManifestLinks(
    val startUrl: String,
    val scope: String,
) {
    /** クエリに | などを含む URL は URI として解釈できないため、クエリとフラグメントを除いて判定する */
    fun contains(url: String): Boolean {
        return resolveInScope(baseUrl = scope, url = url.substringBefore('#').substringBefore('?')) != null
    }

    /** @return 範囲の外か、URL として使えなければ null */
    fun resolveInScope(baseUrl: String, url: String): String? {
        val uri = url.takeIf { it.isNotBlank() }?.let { resolveHttpUri(baseUrl, it) }
        val scopeUri = runCatching { URI(scope) }.getOrNull()
        return if (uri != null && scopeUri != null && isInScope(uri = uri, scope = scopeUri)) uri.toString() else null
    }

    companion object {
        /** マニフェストが無いページは、そのページから始め、サイト全体を範囲とする */
        fun ofPage(pageUrl: String): WebAppManifestLinks = WebAppManifestLinks(
            startUrl = pageUrl,
            // クエリに | などを含む URL は URI として解釈できないため、オリジンだけを取り出す
            scope = URL(pageUrl).let { "${it.protocol}://${it.authority}/" },
        )

        /**
         * 仕様に従い、ページと別オリジンの開始ページや、開始ページを含まない範囲は無視する。
         * @return 開始ページの指定が無いか使えなければ null
         */
        fun parse(manifest: JSONObject, manifestUrl: String, pageUrl: String): WebAppManifestLinks? {
            val startUri = manifest.optString("start_url")
                .takeIf { it.isNotBlank() }
                ?.let { resolveHttpUri(manifestUrl, it) }
                ?.takeIf { isSameOrigin(it, URI(pageUrl)) }
                ?: return null
            val scopeUri = manifest.optString("scope")
                .takeIf { it.isNotBlank() }
                ?.let { resolveHttpUri(manifestUrl, it) }
                ?.takeIf { isInScope(uri = startUri, scope = it) }
                ?: startUri.resolve(".")
            return WebAppManifestLinks(
                startUrl = startUri.toString(),
                scope = scopeUri.toString(),
            )
        }

        private fun resolveHttpUri(baseUrl: String, url: String): URI? {
            return runCatching { URI(baseUrl).resolve(url) }
                .getOrNull()
                ?.takeIf { isHttpUri(it.toString()) && !it.host.isNullOrBlank() }
        }

        private fun isInScope(uri: URI, scope: URI): Boolean {
            return isSameOrigin(uri, scope) && encodedPath(uri).startsWith(encodedPath(scope))
        }

        /** %2F と / は別の文字として扱われるため、デコードせずに比べる。日本語などはエンコードして揃える */
        private fun encodedPath(uri: URI): String = URI(uri.toASCIIString()).rawPath.orEmpty()

        private fun isSameOrigin(first: URI, second: URI): Boolean {
            return first.scheme.equals(second.scheme, ignoreCase = true) &&
                first.host.equals(second.host, ignoreCase = true) &&
                effectivePort(first) == effectivePort(second)
        }

        private fun effectivePort(uri: URI): Int {
            return when {
                uri.port != -1 -> uri.port
                uri.scheme.equals("https", ignoreCase = true) -> 443
                else -> 80
            }
        }
    }
}
