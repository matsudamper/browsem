package net.matsudamper.browser.data.camera

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CameraDeviceRepository(context: Context) {
    private val cameraManager = context.applicationContext.getSystemService(CameraManager::class.java)

    /** 映像を取得できるカメラを、端末が報告する順で返す */
    suspend fun getCameraDevices(): List<CameraDevice> {
        return withContext(Dispatchers.IO) {
            runCatching { cameraManager.cameraIdList.toList() }
                .onFailure { Log.w(TAG, "カメラ一覧を取得できませんでした", it) }
                .getOrDefault(listOf())
                .mapNotNull { cameraId ->
                    runCatching { cameraManager.getCameraCharacteristics(cameraId) }
                        .onFailure { Log.w(TAG, "カメラ情報を取得できませんでした: id=$cameraId", it) }
                        .getOrNull()
                        ?.takeIf { it.supportsVideoCapture() }
                        ?.toCameraDevice(cameraId)
                }
        }
    }

    private fun CameraCharacteristics.supportsVideoCapture(): Boolean {
        val outputSizes = get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(SurfaceTexture::class.java)
            .orEmpty()
        return outputSizes.isNotEmpty()
    }

    private fun CameraCharacteristics.toCameraDevice(cameraId: String): CameraDevice {
        return CameraDevice(
            id = cameraId,
            facing = when (get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_FRONT -> CameraDevice.Facing.Front
                CameraCharacteristics.LENS_FACING_EXTERNAL -> CameraDevice.Facing.External
                else -> CameraDevice.Facing.Back
            },
            equivalentFocalLengthMm = equivalentFocalLengthMm(),
        )
    }

    private fun CameraCharacteristics.equivalentFocalLengthMm(): Int? {
        val focalLength = get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val sensorSize = get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        return if (focalLength != null && sensorSize != null) {
            val sensorDiagonal = hypot(sensorSize.width, sensorSize.height)
            (focalLength * FULL_FRAME_DIAGONAL_MM / sensorDiagonal)
                .takeIf { it.isFinite() && it > 0 }
                ?.roundToInt()
        } else {
            null
        }
    }

    private companion object {
        const val TAG = "CameraDeviceRepository"
        const val FULL_FRAME_DIAGONAL_MM = 43.27f
    }
}
