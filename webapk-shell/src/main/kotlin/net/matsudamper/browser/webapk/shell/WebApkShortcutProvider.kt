package net.matsudamper.browser.webapk.shell

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import net.matsudamper.browser.webapk.builder.WebApkManifestValues
import net.matsudamper.browser.webapk.builder.WebApkMetadata

/** 一度も起動していなくてもショートカットを出せるよう、インストールした本体から登録を頼めるようにする */
class WebApkShortcutProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val context = context
        if (method == WebApkManifestValues.METHOD_PUBLISH_SHORTCUTS &&
            context != null &&
            callingPackage == context.readMetadata(WebApkMetadata.HOST_PACKAGE)
        ) {
            val callingIdentity = Binder.clearCallingIdentity()
            try {
                WebApkShortcutPublisher(context).publish()
            } finally {
                Binder.restoreCallingIdentity(callingIdentity)
            }
        }
        return null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
