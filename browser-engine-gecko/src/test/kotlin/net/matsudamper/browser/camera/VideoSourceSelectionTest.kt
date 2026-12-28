package net.matsudamper.browser.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VideoSourceSelectionTest {
    @Test
    fun `前面カメラが端末の逆順なら標準の前面カメラを選ぶ`() {
        assertEquals(1, selectVideoSourceIndex(listOf("Facing front:3", "Facing front:1", "Facing back:0")))
    }

    @Test
    fun `サイトの希望で並びが変わっていれば先頭を選ぶ`() {
        assertEquals(0, selectVideoSourceIndex(listOf("Facing front:1", "Facing front:3", "Facing back:0")))
        assertEquals(0, selectVideoSourceIndex(listOf("Facing back:0", "Facing back:2", "Facing front:3", "Facing front:1")))
    }

    @Test
    fun `カメラ以外の映像ソースは先頭を選ぶ`() {
        assertEquals(0, selectVideoSourceIndex(listOf("Screen")))
        assertNull(selectVideoSourceIndex(listOf()))
    }
}
