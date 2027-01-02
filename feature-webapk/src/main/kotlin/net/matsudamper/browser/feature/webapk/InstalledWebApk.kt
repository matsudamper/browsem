package net.matsudamper.browser.feature.webapk

data class InstalledWebApk(
    val packageName: String,
    val label: String,
    val launchUri: String?,
    val scope: String?,
    internal val shortcutsJson: String?,
    internal val shareTargetJson: String?,
)
