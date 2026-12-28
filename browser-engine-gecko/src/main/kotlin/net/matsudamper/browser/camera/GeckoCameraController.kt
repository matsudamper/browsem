package net.matsudamper.browser.camera

import android.content.Context
import android.hardware.camera2.CameraManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 倍率と向き。どのレンズを使うかは倍率から決まる */
data class CameraControlState(
    val zoom: Float,
    val minZoom: Float,
    val maxZoom: Float,
    val canSwitchFacing: Boolean,
)

/**
 * ページが使用中のカメラのズームと向きを変える。メインスレッドから使う。
 *
 * @param mainScope メインスレッドで動く、プロセスと同じ寿命のスコープ
 */
class GeckoCameraController(
    context: Context,
    private val mainScope: CoroutineScope,
) {
    private class Usage(
        val camera: GeckoCameraCapture.ActiveCamera,
        val cameras: List<ZoomCamera>,
        var facing: ZoomCamera.Facing,
        var plan: CameraZoomPlan,
        var cameraId: String,
        var zoom: Float,
        var isSwitching: Boolean,
    )

    private val cameraManager = context.applicationContext.getSystemService(CameraManager::class.java)
    private var usage: Usage? = null

    private val mutableState = MutableStateFlow<CameraControlState?>(null)

    /** カメラを使用していない間は null */
    val state: StateFlow<CameraControlState?> = mutableState.asStateFlow()

    init {
        mainScope.launch {
            GeckoCameraCapture.activeCamera.collectLatest { camera ->
                usage = null
                publishState()
                if (camera != null) {
                    val cameras = withContext(Dispatchers.Default) { cameraManager.findZoomCameras() }
                    usage = createUsage(camera = camera, cameras = cameras)
                    publishState()
                }
            }
        }
    }

    fun setZoom(zoom: Float) {
        val usage = usage ?: return
        usage.zoom = zoom.coerceIn(usage.plan.minZoom, usage.plan.maxZoom)
        publishState()
        applyTarget(usage)
    }

    fun switchFacing() {
        val usage = usage ?: return
        val facing = usage.facing.opposite()
        val facingCameras = usage.cameras.filter { it.facing == facing }
        if (facingCameras.isEmpty()) return
        usage.facing = facing
        usage.plan = CameraZoomPlan(facingCameras)
        usage.zoom = 1f
        publishState()
        applyTarget(usage)
    }

    private fun createUsage(
        camera: GeckoCameraCapture.ActiveCamera,
        cameras: List<ZoomCamera>,
    ): Usage? {
        val initialCamera = cameras.firstOrNull { it.id == camera.initialCameraId } ?: return null
        val plan = CameraZoomPlan(cameras.filter { it.facing == initialCamera.facing })
        return Usage(
            camera = camera,
            cameras = cameras,
            facing = initialCamera.facing,
            plan = plan,
            cameraId = initialCamera.id,
            zoom = plan.initialZoom(initialCamera.id),
            isSwitching = false,
        )
    }

    private fun applyTarget(usage: Usage) {
        if (usage.isSwitching) return
        val target = usage.plan.resolve(usage.zoom)
        if (target.cameraId == usage.cameraId) {
            GeckoCameraCapture.setZoomRatio(target.zoomRatio)
        } else {
            usage.isSwitching = true
            GeckoCameraCapture.switchCamera(camera = usage.camera, target = target) { success ->
                mainScope.launch { onSwitchFinished(usage = usage, target = target, success = success) }
            }
        }
    }

    private fun onSwitchFinished(usage: Usage, target: CameraZoomPlan.Target, success: Boolean) {
        if (this.usage !== usage) return
        usage.isSwitching = false
        if (success) {
            usage.cameraId = target.cameraId
            // 切り替えている間に変わった倍率や向きを反映する
            applyTarget(usage)
        } else {
            this.usage = null
            publishState()
        }
    }

    private fun publishState() {
        mutableState.value = usage?.let { usage ->
            CameraControlState(
                zoom = usage.zoom,
                minZoom = usage.plan.minZoom,
                maxZoom = usage.plan.maxZoom,
                canSwitchFacing = usage.cameras.any { it.facing == usage.facing.opposite() },
            )
        }
    }
}
