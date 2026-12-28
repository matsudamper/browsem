package net.matsudamper.browser.camera

import org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource

private val frontCameraNamePattern = Regex("""^Facing front:(\d+)$""")

/**
 * サイトの条件を満たし、希望に近い順に並んだ映像ソースから使うものを選ぶ。
 *
 * GeckoView は前面カメラを端末の報告と逆の順に並べるため、サイトが特定のカメラを希望していなくても
 * 標準ではない前面カメラが先頭になる。並びが端末の逆順のままなら、標準の前面カメラを選ぶ。
 */
internal fun selectVideoSource(sources: List<MediaSource>): MediaSource? {
    val index = selectVideoSourceIndex(sources.map { it.name.orEmpty() })
    return index?.let { sources[it] }
}

internal fun selectVideoSourceIndex(sourceNames: List<String>): Int? {
    if (sourceNames.isEmpty()) return null
    val leadingFrontCameraIds = sourceNames
        .map { name -> frontCameraNamePattern.find(name)?.groupValues?.get(1)?.toIntOrNull() }
        .takeWhile { it != null }
        .filterNotNull()
    val isGeckoDefaultOrder = leadingFrontCameraIds.zipWithNext().all { (current, next) -> current > next }
    return if (isGeckoDefaultOrder) (leadingFrontCameraIds.size - 1).coerceAtLeast(0) else 0
}
