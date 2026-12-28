package net.matsudamper.browser.data.camera

/**
 * @param id Android の CameraManager におけるカメラ ID
 * @param equivalentFocalLengthMm 35mm 判換算の焦点距離。端末から取得できない場合は null
 */
data class CameraDevice(
    val id: String,
    val facing: Facing,
    val equivalentFocalLengthMm: Int?,
) {
    enum class Facing {
        Front,
        Back,
        External,
    }
}
