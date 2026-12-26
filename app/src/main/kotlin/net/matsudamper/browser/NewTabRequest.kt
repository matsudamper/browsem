package net.matsudamper.browser

/**
 * 外部 Intent 等から新規タブを開く際の要求。
 *
 * [customTabHandoffToken] が指定されている場合は、カスタムタブが [CustomTabHandoffStore] へ預けた
 * GeckoSession をそのままタブへ載せる。読み込みが走らないため、ワンタイムトークンや POST 結果の
 * ページも表示したまま引き継げる。預けられたセッションが閉じている（コンテンツプロセスの停止後など）
 * ときは、一緒に預けられた SessionState から復元する。
 */
internal data class NewTabRequest(
    val url: String,
    val customTabHandoffToken: String? = null,
    val referrerUrl: String? = null,
)
