package net.matsudamper.browser.camera

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import kotlin.math.hypot

/**
 * @param equivalentFocalLengthMm 35mm 判換算の焦点距離。端末から取得できない場合は null
 * @param bundledLensFocalLengthsMm 倍率に応じて端末が切り替える、束ねられたレンズの焦点距離
 */
internal data class CameraSpec(
    val id: String,
    val facing: Facing,
    val equivalentFocalLengthMm: Float?,
    val minZoomRatio: Float,
    val maxZoomRatio: Float,
    val bundledLensFocalLengthsMm: List<Float>,
) {
    enum class Facing {
        Front,
        Back,
        External,
        ;

        fun opposite(): Facing = if (this == Front) Back else Front
    }
}

private const val TAG = "CameraSpec"
private const val FULL_FRAME_DIAGONAL_MM = 43.27f

/** 映像を取得できるカメラを、端末が報告する順で返す */
internal fun CameraManager.findCameraSpecs(): List<CameraSpec> {
    return runCatching { cameraIdList.toList() }
        .onFailure { Log.w(TAG, "カメラ一覧を取得できませんでした", it) }
        .getOrDefault(listOf())
        .mapNotNull { cameraId ->
            runCatching { getCameraCharacteristics(cameraId) }
                .onFailure { Log.w(TAG, "カメラ情報を取得できませんでした: id=$cameraId", it) }
                .getOrNull()
                ?.takeIf { it.supportsVideoCapture() }
                ?.toCameraSpec(cameraId = cameraId, cameraManager = this)
        }
}

private fun CameraCharacteristics.supportsVideoCapture(): Boolean {
    val outputSizes = get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        ?.getOutputSizes(SurfaceTexture::class.java)
        .orEmpty()
    return outputSizes.isNotEmpty()
}

private fun CameraCharacteristics.toCameraSpec(cameraId: String, cameraManager: CameraManager): CameraSpec {
    val zoomRange = get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
    return CameraSpec(
        id = cameraId,
        facing = when (get(CameraCharacteristics.LENS_FACING)) {
            CameraCharacteristics.LENS_FACING_FRONT -> CameraSpec.Facing.Front
            CameraCharacteristics.LENS_FACING_EXTERNAL -> CameraSpec.Facing.External
            else -> CameraSpec.Facing.Back
        },
        equivalentFocalLengthMm = equivalentFocalLengthMm(),
        minZoomRatio = zoomRange?.lower ?: 1f,
        maxZoomRatio = zoomRange?.upper ?: 1f,
        bundledLensFocalLengthsMm = physicalCameraIds.mapNotNull { physicalCameraId ->
            runCatching { cameraManager.getCameraCharacteristics(physicalCameraId) }
                .onFailure { Log.w(TAG, "レンズの情報を取得できませんでした: id=$physicalCameraId", it) }
                .getOrNull()
                ?.equivalentFocalLengthMm()
        },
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
