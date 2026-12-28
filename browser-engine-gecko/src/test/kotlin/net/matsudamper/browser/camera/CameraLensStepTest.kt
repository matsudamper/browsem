package net.matsudamper.browser.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraLensStepTest {
    @Test
    fun `別のカメラとして公開されたレンズは等倍で使う`() {
        val steps = createCameraLensSteps(listOf(camera("0", focalLength = 20f), camera("2", focalLength = 10f)))

        assertEquals(
            listOf(CameraLensStep(0.5f, "2", 1f), CameraLensStep(1f, "0", 1f)),
            steps,
        )
    }

    @Test
    fun `束ねられたレンズは標準のカメラの倍率で使う`() {
        val steps = createCameraLensSteps(
            listOf(
                camera("0", focalLength = 20f, minZoom = 0.5f, bundledFocalLengths = listOf(10f, 20f, 60f)),
                camera("2", focalLength = 10f),
            ),
        )

        assertEquals(
            listOf(CameraLensStep(0.5f, "0", 0.5f), CameraLensStep(1f, "0", 1f), CameraLensStep(3f, "0", 3f)),
            steps,
        )
    }

    @Test
    fun `標準のカメラの倍率が届かない束ねられたレンズは別のカメラを使う`() {
        val steps = createCameraLensSteps(
            listOf(
                camera("0", focalLength = 20f, bundledFocalLengths = listOf(10f, 20f)),
                camera("2", focalLength = 10f),
            ),
        )

        assertEquals(listOf(CameraLensStep(0.5f, "2", 1f), CameraLensStep(1f, "0", 1f)), steps)
    }

    @Test
    fun `画角がほぼ同じカメラは並べない`() {
        val steps = createCameraLensSteps(listOf(camera("1", focalLength = 25f), camera("3", focalLength = 24.5f)))

        assertEquals(listOf(CameraLensStep(1f, "1", 1f)), steps)
    }

    @Test
    fun `別の倍率に代表させたカメラを使用中なら同じ画角の倍率を返す`() {
        val cameras = listOf(
            camera("0", focalLength = 20f, minZoom = 0.5f, bundledFocalLengths = listOf(10f, 20f, 60f)),
            camera("2", focalLength = 10f),
        )

        val currentStep = createCameraLensSteps(cameras)
            .findCurrentStep(cameras = cameras, cameraId = "2", zoomRatio = 1f)

        assertEquals(CameraLensStep(0.5f, "0", 0.5f), currentStep)
    }

    private fun camera(
        id: String,
        focalLength: Float,
        minZoom: Float = 1f,
        bundledFocalLengths: List<Float> = listOf(),
    ): CameraSpec {
        return CameraSpec(
            id = id,
            facing = CameraSpec.Facing.Back,
            equivalentFocalLengthMm = focalLength,
            minZoomRatio = minZoom,
            maxZoomRatio = 8f,
            bundledLensFocalLengthsMm = bundledFocalLengths,
        )
    }
}
