package net.matsudamper.browser.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.CameraVideoCapturer

/**
 * GeckoView 内の libwebrtc が開いているカメラを操作する窓口。
 *
 * GeckoView はズームと使用中のカメラの切り替えを公開していない。`gecko-camera-hooks-convention` が
 * GeckoView のカメラのクラスを書き換え、[JvmStatic] の関数をカメラのスレッドから呼び出す。
 * 関数の名前や引数を変える場合は、書き換える側も合わせる。
 */
object GeckoCameraCapture {
    private const val TAG = "GeckoCameraCapture"
    private const val DEFAULT_ZOOM_RATIO = 1f

    internal class ActiveCamera(
        val capturer: CameraVideoCapturer,
        val initialCameraId: String,
    )

    private class RepeatingCapture(
        val session: CameraCaptureSession,
        val requestBuilder: CaptureRequest.Builder,
        val callback: CameraCaptureSession.CaptureCallback?,
        val handler: Handler,
    )

    private val mutableActiveCamera = MutableStateFlow<ActiveCamera?>(null)
    internal val activeCamera: StateFlow<ActiveCamera?> = mutableActiveCamera.asStateFlow()

    private val latestRequestBuilder = ThreadLocal<CaptureRequest.Builder>()

    @Volatile
    private var repeatingCapture: RepeatingCapture? = null

    @Volatile
    private var zoomRatio = DEFAULT_ZOOM_RATIO

    @JvmStatic
    fun buildCaptureRequest(builder: CaptureRequest.Builder): CaptureRequest {
        latestRequestBuilder.set(builder)
        builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
        return builder.build()
    }

    @JvmStatic
    fun setRepeatingRequest(
        session: CameraCaptureSession,
        request: CaptureRequest,
        callback: CameraCaptureSession.CaptureCallback?,
        handler: Handler,
    ): Int {
        val builder = latestRequestBuilder.get()
        latestRequestBuilder.remove()
        repeatingCapture = if (builder != null) {
            RepeatingCapture(
                session = session,
                requestBuilder = builder,
                callback = callback,
                handler = handler,
            )
        } else {
            null
        }
        return session.setRepeatingRequest(request, callback, handler)
    }

    @JvmStatic
    fun onCapturerStarted(capturer: CameraVideoCapturer?, cameraId: String, success: Boolean) {
        // カメラを切り替えた後にも、最初に開いたカメラの ID のまま呼ばれる
        if (!success || capturer == null || mutableActiveCamera.value?.capturer === capturer) return
        // Camera1 で動く端末はズームを指定できない
        if (repeatingCapture == null) return
        mutableActiveCamera.value = ActiveCamera(capturer = capturer, initialCameraId = cameraId)
    }

    @JvmStatic
    fun onCapturerStopped(capturer: CameraVideoCapturer?) {
        if (mutableActiveCamera.value?.capturer !== capturer) return
        mutableActiveCamera.value = null
        repeatingCapture = null
        zoomRatio = DEFAULT_ZOOM_RATIO
    }

    internal fun setZoomRatio(ratio: Float) {
        zoomRatio = ratio
        val capture = repeatingCapture ?: return
        capture.handler.post {
            if (repeatingCapture !== capture) return@post
            runCatching {
                capture.requestBuilder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
                capture.session.setRepeatingRequest(
                    capture.requestBuilder.build(),
                    capture.callback,
                    capture.handler,
                )
            }.onFailure { Log.w(TAG, "ズームを変更できませんでした: ratio=$ratio", it) }
        }
    }

    internal fun switchCamera(
        camera: ActiveCamera,
        target: CameraZoomPlan.Target,
        onFinished: (success: Boolean) -> Unit,
    ) {
        zoomRatio = target.zoomRatio
        repeatingCapture = null
        camera.capturer.switchCamera(
            object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                    onFinished(true)
                }

                override fun onCameraSwitchError(errorDescription: String?) {
                    Log.w(TAG, "カメラを切り替えられませんでした: $errorDescription")
                    onFinished(false)
                }
            },
            target.cameraId,
        )
    }
}
