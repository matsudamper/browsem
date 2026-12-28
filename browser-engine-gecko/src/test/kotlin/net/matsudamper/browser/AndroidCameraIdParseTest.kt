package net.matsudamper.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidCameraIdParseTest {

    @Test
    fun camera2の名前からカメラIDを取り出す() {
        assertEquals("0", parseAndroidCameraId("Facing back:0"))
        assertEquals("1", parseAndroidCameraId("Facing front:1"))
    }

    @Test
    fun 赤外線カメラの接尾辞を除いてカメラIDを取り出す() {
        assertEquals("4", parseAndroidCameraId("Facing front:4 (infrared)"))
    }

    @Test
    fun camera1の名前からカメラIDを取り出す() {
        assertEquals("0", parseAndroidCameraId("Facing back:Camera 0, Facing back, Orientation 90"))
    }

    @Test
    fun カメラIDを含まない名前はnullになる() {
        assertNull(parseAndroidCameraId(""))
        assertNull(parseAndroidCameraId("Default Video Device"))
    }
}
