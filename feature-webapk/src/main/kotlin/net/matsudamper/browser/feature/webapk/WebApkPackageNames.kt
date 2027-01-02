package net.matsudamper.browser.feature.webapk

import android.content.Context
import java.util.UUID
import net.matsudamper.browser.data.WebAppId

/** ウェブアプリ ID と APK のパッケージ名を相互に変換する */
internal class WebApkPackageNames(hostPackageName: String) {
    // パッケージ名の各要素は英字で始まる必要があるため、UUID の前に w を付ける
    private val prefix = "$hostPackageName.webapk.w"

    /** @return ID が UUID 形式でなければ null */
    fun fromWebAppId(webAppId: WebAppId): String? {
        val uuid = runCatching { UUID.fromString(webAppId.value) }.getOrNull()
        return if (uuid == null || uuid.toString() != webAppId.value) {
            null
        } else {
            prefix + webAppId.value.replace("-", "")
        }
    }

    fun toWebAppId(packageName: String): WebAppId? {
        val match = if (packageName.startsWith(prefix)) {
            UUID_HEX.matchEntire(packageName.removePrefix(prefix))
        } else {
            null
        }
        return if (match == null) null else WebAppId(match.groupValues.drop(1).joinToString("-"))
    }

    private companion object {
        private val UUID_HEX = Regex("([0-9a-f]{8})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{12})")
    }
}

/** [packageName] が、このブラウザの作ったウェブアプリの APK か */
fun Context.isWebApkPackage(packageName: String): Boolean {
    return WebApkPackageNames(hostPackageName = this.packageName).toWebAppId(packageName) != null
}
