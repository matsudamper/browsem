package net.matsudamper.browser.webapk.shell

import android.content.Context
import android.content.pm.PackageManager

/** @return 書き込まれていなければ空文字 */
internal fun Context.readMetadata(name: String): String {
    return packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
        .metaData
        .getString(name)
        .orEmpty()
}
