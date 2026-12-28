package net.matsudamper.browser.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraZoomPlanTest {
    @Test
    fun `標準より引くと超広角のカメラへ切り替わる`() {
        val plan = CameraZoomPlan(listOf(camera("0", focalLength = 23f), camera("2", focalLength = 11.5f)))

        assertEquals(0.5f, plan.minZoom, DELTA)
        assertTarget("2", 1.2f, plan.resolve(0.6f))
        assertTarget("0", 1f, plan.resolve(1f))
        assertTarget("0", 3f, plan.resolve(3f))
    }

    @Test
    fun `レンズを束ねたカメラは倍率の範囲内なら端末に任せる`() {
        val plan = CameraZoomPlan(
            listOf(
                camera("0", focalLength = 20f, minZoom = 0.5f, switchesLens = true),
                camera("2", focalLength = 10f),
                camera("4", focalLength = 60f),
            ),
        )

        assertTarget("0", 0.5f, plan.resolve(0.5f))
        assertTarget("0", 3f, plan.resolve(3f))
    }

    @Test
    fun `束ねられていない望遠のカメラは届く倍率から使う`() {
        val plan = CameraZoomPlan(listOf(camera("0", focalLength = 20f), camera("4", focalLength = 60f)))

        assertTarget("0", 2.9f, plan.resolve(2.9f))
        assertTarget("4", 1f, plan.resolve(3f))
        assertTarget("4", 2f, plan.resolve(6f))
    }

    @Test
    fun `少し狭いだけのカメラには切り替えない`() {
        val plan = CameraZoomPlan(listOf(camera("1", focalLength = 24f), camera("3", focalLength = 27f)))

        assertTarget("1", 2f, plan.resolve(2f))
    }

    @Test
    fun `標準以外のカメラで始まった場合はその画角の倍率から始める`() {
        val plan = CameraZoomPlan(listOf(camera("1", focalLength = 30f), camera("3", focalLength = 24f)))

        assertEquals(0.8f, plan.initialZoom("3"), DELTA)
        assertTarget("3", 1f, plan.resolve(0.8f))
    }

    private fun camera(
        id: String,
        focalLength: Float,
        minZoom: Float = 1f,
        switchesLens: Boolean = false,
    ): ZoomCamera {
        return ZoomCamera(
            id = id,
            facing = ZoomCamera.Facing.Back,
            equivalentFocalLengthMm = focalLength,
            minZoomRatio = minZoom,
            maxZoomRatio = 8f,
            switchesLensByZoom = switchesLens,
        )
    }

    private fun assertTarget(cameraId: String, zoomRatio: Float, actual: CameraZoomPlan.Target) {
        assertEquals(cameraId, actual.cameraId)
        assertEquals(zoomRatio, actual.zoomRatio, DELTA)
    }

    private companion object {
        const val DELTA = 0.001f
    }
}
