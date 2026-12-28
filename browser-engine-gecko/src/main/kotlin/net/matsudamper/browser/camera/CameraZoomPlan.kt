package net.matsudamper.browser.camera

import kotlin.math.abs

/**
 * 同じ向きのカメラを、標準のカメラを 1 倍とする 1 本のズームとして扱う。
 *
 * @param cameras 端末が報告する順に並んだ、同じ向きのカメラ。先頭を標準とする
 */
internal class CameraZoomPlan(cameras: List<ZoomCamera>) {
    data class Target(val cameraId: String, val zoomRatio: Float)

    private class Lens(
        val camera: ZoomCamera,
        val magnification: Float,
    ) {
        val minZoom = camera.minZoomRatio * magnification
        val maxZoom = camera.maxZoomRatio * magnification
    }

    private val primary = Lens(camera = cameras.first(), magnification = 1f)
    private val lenses = listOf(primary) + cameras.drop(1).mapNotNull { camera -> createSecondaryLens(camera) }

    val minZoom: Float = lenses.minOf { it.minZoom }
    val maxZoom: Float = lenses.maxOf { it.maxZoom }.coerceAtMost(MAX_ZOOM).coerceAtLeast(minZoom)

    /** [cameraId] のカメラを等倍で使っているときの、標準のカメラから見た倍率 */
    fun initialZoom(cameraId: String): Float {
        val lens = lenses.firstOrNull { it.camera.id == cameraId } ?: primary
        return lens.magnification.coerceIn(minZoom, maxZoom)
    }

    fun resolve(zoom: Float): Target {
        val coveringLenses = lenses.filter { zoom in it.minZoom..it.maxZoom }
        val lens = if (primary.camera.switchesLensByZoom && primary in coveringLenses) {
            primary
        } else {
            coveringLenses.filter { it.magnification <= zoom }.maxByOrNull { it.magnification }
                ?: coveringLenses.firstOrNull()
                ?: lenses.minBy { minOf(abs(it.minZoom - zoom), abs(it.maxZoom - zoom)) }
        }
        return Target(
            cameraId = lens.camera.id,
            zoomRatio = (zoom / lens.magnification).coerceIn(lens.camera.minZoomRatio, lens.camera.maxZoomRatio),
        )
    }

    private fun createSecondaryLens(camera: ZoomCamera): Lens? {
        val primaryFocalLength = primary.camera.equivalentFocalLengthMm
        val focalLength = camera.equivalentFocalLengthMm
        return if (primaryFocalLength == null || focalLength == null) {
            null
        } else {
            Lens(camera = camera, magnification = focalLength / primaryFocalLength)
                .takeIf { it.magnification < 1f || it.magnification >= MIN_TELEPHOTO_MAGNIFICATION }
        }
    }

    private companion object {
        const val MAX_ZOOM = 10f

        // 同じカメラを少し狭く切り出しただけの項目へ切り替えても、映像が途切れるだけで画質は上がらない
        const val MIN_TELEPHOTO_MAGNIFICATION = 1.5f
    }
}
