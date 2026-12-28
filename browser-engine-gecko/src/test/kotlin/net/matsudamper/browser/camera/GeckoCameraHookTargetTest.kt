package net.matsudamper.browser.camera

import org.junit.Test

class GeckoCameraHookTargetTest {
    @Test
    fun `gecko-camera-hooks-convention が書き換えるクラスが GeckoView にある`() {
        listOf(
            "org.webrtc.Camera2Session\$CaptureSessionCallback",
            "org.webrtc.videoengine.VideoCaptureAndroid",
        ).forEach { className ->
            Class.forName(className, false, javaClass.classLoader)
        }
    }
}
