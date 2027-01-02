package net.matsudamper.browser.webapk.builder

/** :webapk-shell のマニフェストに書かれた、置き換え対象の値 */
internal object WebApkTemplate {
    private const val PACKAGE_NAME = "net.matsudamper.browser.webapk.template"
    private const val LABEL = "WEBAPK_LABEL"
    private const val HOST_PACKAGE = "WEBAPK_HOST_PACKAGE"
    private const val HOST_ACTIVITY = "WEBAPK_HOST_ACTIVITY"
    private const val LAUNCH_URI = "WEBAPK_LAUNCH_URI"
    private const val SCOPE = "WEBAPK_SCOPE"
    private const val SCOPE_SCHEME = "WEBAPK_SCOPE_SCHEME"
    private const val SCOPE_HOST = "WEBAPK_SCOPE_HOST"
    private const val CONTENT_HASH = "WEBAPK_CONTENT_HASH"
    private const val DISPLAY = "WEBAPK_DISPLAY"
    private const val SHORTCUTS = "WEBAPK_SHORTCUTS"
    private const val SHORTCUT_AUTHORITY = "WEBAPK_SHORTCUT_AUTHORITY"
    private const val SHARE_TARGET = "WEBAPK_SHARE_TARGET"
    private const val SHARE_INTENT_ACTION = "WEBAPK_SHARE_INTENT_ACTION"
    private const val SCOPE_PATH = "/WEBAPK_SCOPE_PATH"

    private const val LIGHT_BACKGROUND_COLOR = 0xFF01E2F3.toInt()
    private const val DARK_BACKGROUND_COLOR = 0xFF01E2F4.toInt()
    private const val DEFAULT_LIGHT_BACKGROUND_COLOR = 0xFFFFFFFF.toInt()
    private const val DEFAULT_DARK_BACKGROUND_COLOR = 0xFF121212.toInt()

    fun colorReplacements(spec: WebApkSpec): Map<Int, Int> = mapOf(
        LIGHT_BACKGROUND_COLOR to (spec.backgroundColor ?: DEFAULT_LIGHT_BACKGROUND_COLOR),
        DARK_BACKGROUND_COLOR to (spec.backgroundColor ?: DEFAULT_DARK_BACKGROUND_COLOR),
    )

    fun manifestReplacements(spec: WebApkSpec): Map<String, String> = mapOf(
        PACKAGE_NAME to spec.packageName,
        LABEL to spec.label,
        HOST_PACKAGE to spec.hostPackageName,
        HOST_ACTIVITY to spec.hostActivityName,
        LAUNCH_URI to spec.launchUri,
        SCOPE to spec.scope.toString(),
        // intent-filter は大文字と小文字を区別し、パスはデコードした値で照合する
        SCOPE_SCHEME to spec.scope.scheme.lowercase(),
        SCOPE_HOST to spec.scope.host.lowercase(),
        SCOPE_PATH to spec.scope.path.ifEmpty { "/" },
        CONTENT_HASH to spec.contentHash,
        DISPLAY to spec.displayJson,
        SHORTCUTS to spec.shortcutsJson,
        SHORTCUT_AUTHORITY to spec.packageName + WebApkManifestValues.SHORTCUT_AUTHORITY_SUFFIX,
        SHARE_TARGET to spec.shareTargetJson,
        // マニフェストの要素は消せないため、共有を受け取らないアプリでは、どの Intent にも一致しない action にする
        SHARE_INTENT_ACTION to if (spec.shareTargetJson.isEmpty()) {
            "net.matsudamper.browser.webapk.SHARE_NOT_SUPPORTED"
        } else {
            "android.intent.action.SEND"
        },
    )
}
