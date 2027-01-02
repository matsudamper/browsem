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
    private const val SHORTCUTS = "WEBAPK_SHORTCUTS"
    private const val SHORTCUT_AUTHORITY = "WEBAPK_SHORTCUT_AUTHORITY"
    private const val SHARE_TARGET = "WEBAPK_SHARE_TARGET"
    private const val SHARE_INTENT_ACTION = "WEBAPK_SHARE_INTENT_ACTION"
    private const val SCOPE_PATH = "/WEBAPK_SCOPE_PATH"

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
