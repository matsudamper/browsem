package net.matsudamper.browser

import org.mozilla.geckoview.GeckoSession

/**
 * getUserMedia の要求に対して選択できる映像ソース。
 *
 * @param cameraId Android の CameraManager におけるカメラ ID。カメラ以外のソースや、ID を特定できない場合は null
 */
class VideoSourceCandidate private constructor(
    internal val mediaSource: GeckoSession.PermissionDelegate.MediaSource,
    val cameraId: String?,
) {
    internal companion object {
        fun from(mediaSource: GeckoSession.PermissionDelegate.MediaSource): VideoSourceCandidate {
            return VideoSourceCandidate(
                mediaSource = mediaSource,
                cameraId = if (mediaSource.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_CAMERA) {
                    parseAndroidCameraId(mediaSource.name.orEmpty())
                } else {
                    null
                },
            )
        }
    }
}

private val camera2NamePattern = Regex("""^Facing (?:front|back):([^,]+?)(?: \(infrared\))?$""")
private val camera1NamePattern = Regex("""\bCamera (\d+), Facing (?:front|back)\b""")

/**
 * GeckoView はカメラ ID を直接公開していないため、ソース名から取り出す。
 * 名前は Camera2 では「Facing back:0」、Camera1 では「Facing back:Camera 0, Facing back, Orientation 90」になる。
 */
internal fun parseAndroidCameraId(sourceName: String): String? {
    val match = camera2NamePattern.find(sourceName) ?: camera1NamePattern.find(sourceName)
    return match?.groupValues?.get(1)
}
