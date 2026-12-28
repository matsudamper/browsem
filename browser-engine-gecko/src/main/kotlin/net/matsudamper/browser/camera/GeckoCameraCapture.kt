package net.matsudamper.browser.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.webrtc.CameraVideoCapturer
import org.webrtc.CapturerObserver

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
        val capturerObserver: CapturerObserver,
        val capturer: CameraVideoCapturer,
        cameraId: String,
    ) {
        @Volatile
        var cameraId: String = cameraId
            internal set

        @Volatile
        internal var zoomRatio: Float = DEFAULT_ZOOM_RATIO
    }

    private class RepeatingCapture(
        val session: CameraCaptureSession,
        val requestBuilder: CaptureRequest.Builder,
        val callback: CameraCaptureSession.CaptureCallback?,
        val handler: Handler,
    )

    private val mutableActiveCameras = MutableStateFlow<List<ActiveCamera>>(listOf())
    internal val activeCameras: StateFlow<List<ActiveCamera>> = mutableActiveCameras.asStateFlow()

    private val latestRequestBuilder = ThreadLocal<CaptureRequest.Builder>()
    private val repeatingCaptures = ConcurrentHashMap<String, RepeatingCapture>()

    @JvmStatic
    fun buildCaptureRequest(builder: CaptureRequest.Builder): CaptureRequest {
        latestRequestBuilder.set(builder)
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
        if (builder == null) return session.setRepeatingRequest(request, callback, handler)

        val cameraId = session.device.id
        repeatingCaptures[cameraId] = RepeatingCapture(
            session = session,
            requestBuilder = builder,
            callback = callback,
            handler = handler,
        )
        val zoomRatio = mutableActiveCameras.value.firstOrNull { it.cameraId == cameraId }?.zoomRatio
            ?: DEFAULT_ZOOM_RATIO
        builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoomRatio)
        return session.setRepeatingRequest(builder.build(), callback, handler)
    }

    @JvmStatic
    fun onCapturerStarted(
        capturerObserver: CapturerObserver,
        capturer: CameraVideoCapturer?,
        cameraId: String,
        success: Boolean,
    ) {
        if (!success || capturer == null) return
        // Camera1 で動く端末はズームを指定できない
        if (!repeatingCaptures.containsKey(cameraId)) return
        mutableActiveCameras.update { cameras ->
            // カメラを切り替えた後にも、最初に開いたカメラの ID のまま呼ばれる
            if (cameras.any { it.capturer === capturer }) {
                cameras
            } else {
                cameras + ActiveCamera(
                    capturerObserver = capturerObserver,
                    capturer = capturer,
                    cameraId = cameraId,
                )
            }
        }
    }

    @JvmStatic
    fun onCapturerStopped(capturer: CameraVideoCapturer?) {
        val camera = mutableActiveCameras.value.firstOrNull { it.capturer === capturer } ?: return
        repeatingCaptures.remove(camera.cameraId)
        mutableActiveCameras.update { cameras -> cameras.filterNot { it === camera } }
    }

    internal fun setZoomRatio(camera: ActiveCamera, zoomRatio: Float) {
        camera.zoomRatio = zoomRatio
        val capture = repeatingCaptures[camera.cameraId] ?: return
        capture.handler.post {
            if (repeatingCaptures[camera.cameraId] !== capture) return@post
            runCatching {
                capture.requestBuilder.set(CaptureRequest.CONTROL_ZOOM_RATIO, camera.zoomRatio)
                capture.session.setRepeatingRequest(
                    capture.requestBuilder.build(),
                    capture.callback,
                    capture.handler,
                )
            }.onFailure { Log.w(TAG, "倍率を変更できませんでした: ratio=$zoomRatio", it) }
        }
    }

    internal fun switchCamera(
        camera: ActiveCamera,
        step: CameraLensStep,
        onFinished: (success: Boolean) -> Unit,
    ) {
        repeatingCaptures.remove(camera.cameraId)
        camera.cameraId = step.cameraId
        camera.zoomRatio = step.zoomRatio
        camera.capturer.switchCamera(
            object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                    onFinished(true)
                }

                override fun onCameraSwitchError(errorDescription: String?) {
                    Log.w(TAG, "カメラを切り替えられませんでした: $errorDescription")
                    // libwebrtc は切り替えの失敗で撮影が終わっても停止を通知しない。
                    // GeckoView は停止の通知を待ち続けるため、代わりに通知する
                    camera.capturerObserver.onCapturerStopped()
                    onFinished(false)
                }
            },
            step.cameraId,
        )
    }
}
