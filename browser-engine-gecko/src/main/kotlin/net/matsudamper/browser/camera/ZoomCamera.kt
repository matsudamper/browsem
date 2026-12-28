package net.matsudamper.browser.camera

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import kotlin.math.hypot

/**
 * @param equivalentFocalLengthMm 35mm 判換算の焦点距離。端末から取得できない場合は null
 * @param switchesLensByZoom 複数のレンズを束ねていて、倍率に応じて端末がレンズを切り替える
 */
internal data class ZoomCamera(
    val id: String,
    val facing: Facing,
    val equivalentFocalLengthMm: Float?,
    val minZoomRatio: Float,
    val maxZoomRatio: Float,
    val switchesLensByZoom: Boolean,
) {
    enum class Facing {
        Front,
        Back,
        External,
        ;

        fun opposite(): Facing = if (this == Front) Back else Front
    }
}

private const val TAG = "ZoomCamera"
private const val FULL_FRAME_DIAGONAL_MM = 43.27f

/** 映像を取得できるカメラを、端末が報告する順で返す */
internal fun CameraManager.findZoomCameras(): List<ZoomCamera> {
    return runCatching { cameraIdList.toList() }
        .onFailure { Log.w(TAG, "カメラ一覧を取得できませんでした", it) }
        .getOrDefault(listOf())
        .mapNotNull { cameraId ->
            runCatching { getCameraCharacteristics(cameraId) }
                .onFailure { Log.w(TAG, "カメラ情報を取得できませんでした: id=$cameraId", it) }
                .getOrNull()
                ?.takeIf { it.supportsVideoCapture() }
                ?.toZoomCamera(cameraId)
        }
}

private fun CameraCharacteristics.supportsVideoCapture(): Boolean {
    val outputSizes = get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        ?.getOutputSizes(SurfaceTexture::class.java)
        .orEmpty()
    return outputSizes.isNotEmpty()
}

private fun CameraCharacteristics.toZoomCamera(cameraId: String): ZoomCamera {
    val zoomRange = get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
    return ZoomCamera(
        id = cameraId,
        facing = when (get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_FRONT -> ZoomCamera.Facing.Front
            CameraCharacteristics.LENS_FACING_EXTERNAL -> ZoomCamera.Facing.External
            else -> ZoomCamera.Facing.Back
        },
        equivalentFocalLengthMm = equivalentFocalLengthMm(),
        minZoomRatio = zoomRange?.lower ?: 1f,
        maxZoomRatio = zoomRange?.upper ?: 1f,
        switchesLensByZoom = physicalCameraIds.size >= 2,
    ).also {
        Log.i(TAG, "$it, physicalCameraIds=$physicalCameraIds")
    }
}

private fun CameraCharacteristics.equivalentFocalLengthMm(): Float? {
    val focalLength = get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
    val sensorSize = get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
    return if (focalLength != null && sensorSize != null) {
        (focalLength * FULL_FRAME_DIAGONAL_MM / hypot(sensorSize.width, sensorSize.height))
            .takeIf { it.isFinite() && it > 0 }
    } else {
        null
    }
}
