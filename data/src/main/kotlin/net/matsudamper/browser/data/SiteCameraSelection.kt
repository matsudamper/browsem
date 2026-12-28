package net.matsudamper.browser.data

/** サイトごとに使用するカメラの選択 */
sealed interface SiteCameraSelection {
    /** サイトの要求に最も合うカメラを使う */
    data object Auto : SiteCameraSelection

    /** @param cameraId Android の CameraManager におけるカメラ ID */
    data class Specific(val cameraId: String) : SiteCameraSelection
}
