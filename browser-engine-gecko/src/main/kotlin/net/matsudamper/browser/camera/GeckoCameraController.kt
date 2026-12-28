package net.matsudamper.browser.camera

import android.content.Context
import android.hardware.camera2.CameraManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * @param magnifications 選べるレンズの倍率。小さい順に並ぶ
 */
data class CameraControlState(
    val magnifications: List<Float>,
    val selectedMagnification: Float,
    val canSwitchFacing: Boolean,
)

/**
 * ページが使用中のカメラの倍率と向きを変える。メインスレッドから使う。
 *
 * @param mainScope メインスレッドで動く、プロセスと同じ寿命のスコープ
 */
class GeckoCameraController(
    context: Context,
    private val mainScope: CoroutineScope,
) {
    private class Usage(
        val camera: GeckoCameraCapture.ActiveCamera,
        val cameraSpecs: List<CameraSpec>,
        var facing: CameraSpec.Facing,
        var steps: List<CameraLensStep>,
        var selectedStep: CameraLensStep,
        var isSwitching: Boolean,
    )

    private val cameraManager = context.applicationContext.getSystemService(CameraManager::class.java)
    private var usage: Usage? = null

    private val mutableState = MutableStateFlow<CameraControlState?>(null)

    /** 操作できるカメラが無い間は null */
    val state: StateFlow<CameraControlState?> = mutableState.asStateFlow()

    init {
        mainScope.launch {
            GeckoCameraCapture.activeCameras
                // どのページが使っているカメラかは分からないため、同時に使われている間は操作させない
                .map { cameras -> cameras.singleOrNull() }
                .distinctUntilChanged()
                .collectLatest { camera ->
                    usage = null
                    publishState()
                    if (camera != null) {
                        val cameraSpecs = withContext(Dispatchers.Default) { cameraManager.findCameraSpecs() }
                        usage = createUsage(camera = camera, cameraSpecs = cameraSpecs)
                        publishState()
                    }
                }
        }
    }

    fun selectMagnification(magnification: Float) {
        val usage = usage ?: return
        usage.selectedStep = usage.steps.firstOrNull { it.magnification == magnification } ?: return
        publishState()
        applySelectedStep(usage)
    }

    fun switchFacing() {
        val usage = usage ?: return
        val facing = usage.facing.opposite()
        val steps = createCameraLensSteps(usage.cameraSpecs.filter { it.facing == facing })
        if (steps.isEmpty()) return
        usage.facing = facing
        usage.steps = steps
        usage.selectedStep = steps.first { it.magnification == 1f }
        publishState()
        applySelectedStep(usage)
    }

    private fun createUsage(
        camera: GeckoCameraCapture.ActiveCamera,
        cameraSpecs: List<CameraSpec>,
    ): Usage? {
        val cameraSpec = cameraSpecs.firstOrNull { it.id == camera.cameraId } ?: return null
        val facingCameraSpecs = cameraSpecs.filter { it.facing == cameraSpec.facing }
        val steps = createCameraLensSteps(facingCameraSpecs)
        return Usage(
            camera = camera,
            cameraSpecs = cameraSpecs,
            facing = cameraSpec.facing,
            steps = steps,
            selectedStep = steps.findCurrentStep(
                cameras = facingCameraSpecs,
                cameraId = camera.cameraId,
                zoomRatio = camera.zoomRatio,
            ),
            isSwitching = false,
        )
    }

    private fun applySelectedStep(usage: Usage) {
        if (usage.isSwitching) return
        val step = usage.selectedStep
        if (step.cameraId == usage.camera.cameraId) {
            GeckoCameraCapture.setZoomRatio(camera = usage.camera, zoomRatio = step.zoomRatio)
        } else {
            usage.isSwitching = true
            GeckoCameraCapture.switchCamera(camera = usage.camera, step = step) { success ->
                mainScope.launch { onSwitchFinished(usage = usage, success = success) }
            }
        }
    }

    private fun onSwitchFinished(usage: Usage, success: Boolean) {
        if (this.usage !== usage) return
        usage.isSwitching = false
        if (success) {
            // 切り替えている間に選び直された倍率や向きを反映する
            applySelectedStep(usage)
        } else {
            this.usage = null
            publishState()
        }
    }

    private fun publishState() {
        mutableState.value = usage?.let { usage ->
            CameraControlState(
                magnifications = usage.steps.map { it.magnification },
                selectedMagnification = usage.selectedStep.magnification,
                canSwitchFacing = usage.cameraSpecs.any { it.facing == usage.facing.opposite() },
            )
        }
    }
}
