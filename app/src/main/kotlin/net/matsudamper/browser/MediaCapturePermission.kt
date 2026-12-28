package net.matsudamper.browser

import android.Manifest

/** getUserMedia でサイトが要求するデバイスの権限 */
internal enum class MediaCapturePermission(
    val androidPermission: String,
    val displayName: String,
) {
    Camera(
        androidPermission = Manifest.permission.CAMERA,
        displayName = "カメラ",
    ),
    Microphone(
        androidPermission = Manifest.permission.RECORD_AUDIO,
        displayName = "マイク",
    ),
}
