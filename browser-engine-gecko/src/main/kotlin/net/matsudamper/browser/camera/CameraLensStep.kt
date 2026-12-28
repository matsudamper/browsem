package net.matsudamper.browser.camera

import kotlin.math.abs

/**
 * @param magnification 標準のカメラを 1 倍とした、レンズそのものの倍率
 */
internal data class CameraLensStep(
    val magnification: Float,
    val cameraId: String,
    val zoomRatio: Float,
)

// 画角がほぼ同じレンズを並べても、選ぶ意味がない
private const val MIN_MAGNIFICATION_DIFFERENCE = 0.05f

/**
 * デジタルズームにならない倍率だけを、小さい順に返す。
 *
 * @param cameras 端末が報告する順に並んだ、同じ向きのカメラ。先頭を標準とする
 */
internal fun createCameraLensSteps(cameras: List<CameraSpec>): List<CameraLensStep> {
    val primary = cameras.firstOrNull() ?: return listOf()
    val primaryStep = CameraLensStep(magnification = 1f, cameraId = primary.id, zoomRatio = 1f)
    val primaryFocalLength = primary.equivalentFocalLengthMm ?: return listOf(primaryStep)

    val bundledLensSteps = primary.bundledLensFocalLengthsMm
        .map { it / primaryFocalLength }
        .filter { it in primary.minZoomRatio..primary.maxZoomRatio }
        .map { CameraLensStep(magnification = it, cameraId = primary.id, zoomRatio = it) }
    val separateCameraSteps = cameras.drop(1).mapNotNull { camera ->
        camera.equivalentFocalLengthMm?.let { focalLength ->
            CameraLensStep(magnification = focalLength / primaryFocalLength, cameraId = camera.id, zoomRatio = 1f)
        }
    }
    return (listOf(primaryStep) + bundledLensSteps + separateCameraSteps)
        .fold(listOf<CameraLensStep>()) { steps, step ->
            if (steps.any { it.hasSimilarMagnification(step) }) steps else steps + step
        }
        .sortedBy { it.magnification }
}

/**
 * 使用中のカメラに対応する倍率を探す。
 *
 * 画角が同じ別のカメラに代表させた倍率もあるため、カメラが一致しなければ倍率が最も近いものを返す。
 *
 * @param cameras [createCameraLensSteps] に渡したカメラ
 */
internal fun List<CameraLensStep>.findCurrentStep(
    cameras: List<CameraSpec>,
    cameraId: String,
    zoomRatio: Float,
): CameraLensStep {
    val exactStep = firstOrNull { it.cameraId == cameraId && it.zoomRatio == zoomRatio }
    if (exactStep != null) return exactStep

    val primaryFocalLength = cameras.first().equivalentFocalLengthMm
    val focalLength = cameras.first { it.id == cameraId }.equivalentFocalLengthMm
    val magnification = if (primaryFocalLength != null && focalLength != null) {
        focalLength / primaryFocalLength * zoomRatio
    } else {
        1f
    }
    return minBy { abs(it.magnification / magnification - 1f) }
}

private fun CameraLensStep.hasSimilarMagnification(other: CameraLensStep): Boolean {
    return abs(magnification / other.magnification - 1f) < MIN_MAGNIFICATION_DIFFERENCE
}
