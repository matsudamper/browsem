package net.matsudamper.browser

import android.content.Context
import android.content.Intent
import android.os.Bundle

private val quickSharePackageNames = listOf(
    "com.google.android.gms",
    "com.samsung.android.app.sharelive",
    "com.samsung.android.aware.service",
)

/**
 * Web Share API (navigator.share) の共有データを OS 共有シート向けの本文に組み立てる。
 * サイトが指定した空白・改行はそのまま保持する。
 */
internal fun buildWebShareBody(text: String?, uri: String?): String {
    return listOfNotNull(text, uri)
        .filter { it.trim().isNotEmpty() }
        .joinToString("\n")
}

internal fun hasWebShareContent(title: String?, text: String?, uri: String?): Boolean {
    return title?.trim()?.isNotEmpty() == true ||
        text?.trim()?.isNotEmpty() == true ||
        uri?.trim()?.isNotEmpty() == true
}

internal fun buildPlainTextShareIntent(body: String, subject: String?): Intent {
    return Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        if (body.isNotEmpty()) {
            putExtra(Intent.EXTRA_TEXT, body)
        }
        if (subject != null) {
            putExtra(Intent.EXTRA_SUBJECT, subject)
        }
    }
}

internal fun buildPageShareChooserIntent(title: String, url: String): Intent {
    val shareIntent = buildPlainTextShareIntent(body = "$title\n$url", subject = null)
    val urlOnlyExtras = Bundle().apply {
        putString(Intent.EXTRA_TEXT, url)
    }
    val replacementExtras = Bundle().apply {
        quickSharePackageNames.forEach { packageName ->
            putBundle(packageName, urlOnlyExtras)
        }
    }
    return Intent.createChooser(shareIntent, null)
        .putExtra(Intent.EXTRA_REPLACEMENT_EXTRAS, replacementExtras)
}

internal fun canLaunchPlainTextShare(context: Context, body: String, subject: String?): Boolean {
    return buildPlainTextShareIntent(body, subject)
        .resolveActivity(context.packageManager) != null
}
