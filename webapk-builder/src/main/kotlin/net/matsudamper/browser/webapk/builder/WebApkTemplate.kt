package net.matsudamper.browser.webapk.builder

/** :webapk-shell のマニフェストに書かれた、置き換え対象の値 */
internal object WebApkTemplate {
    private const val PACKAGE_NAME = "net.matsudamper.browser.webapk.template"
    private const val LABEL = "WEBAPK_LABEL"
    private const val HOST_PACKAGE = "WEBAPK_HOST_PACKAGE"
    private const val HOST_ACTIVITY = "WEBAPK_HOST_ACTIVITY"
    private const val LAUNCH_URI = "WEBAPK_LAUNCH_URI"

    fun manifestReplacements(spec: WebApkSpec): Map<String, String> = mapOf(
        PACKAGE_NAME to spec.packageName,
        LABEL to spec.label,
        HOST_PACKAGE to spec.hostPackageName,
        HOST_ACTIVITY to spec.hostActivityName,
        LAUNCH_URI to spec.launchUri,
    )
}
