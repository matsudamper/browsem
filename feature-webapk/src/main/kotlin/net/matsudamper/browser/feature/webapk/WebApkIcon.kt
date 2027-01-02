package net.matsudamper.browser.feature.webapk

import android.graphics.Bitmap

/** @param isMaskable 端まで描かれていて、ランチャーの形に切り抜いてよいアイコン */
data class WebApkIcon(
    val bitmap: Bitmap,
    val isMaskable: Boolean,
)
