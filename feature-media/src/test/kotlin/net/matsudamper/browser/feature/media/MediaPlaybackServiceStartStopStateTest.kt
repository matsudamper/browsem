package net.matsudamper.browser.feature.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPlaybackServiceStartStopStateTest {
    private val state = MediaPlaybackServiceStartStopState()

    @Test
    fun 起動要求は停止するまで一度だけ通す() {
        assertTrue(state.requestStart())
        assertFalse(state.requestStart())
        state.onForegroundStarted()
        assertFalse(state.requestStart())
    }

    @Test
    fun foreground化の前に来た停止要求は保留しforeground化の時点でサービスに停止させる() {
        state.requestStart()

        assertFalse(state.requestStop())
        assertTrue(state.onForegroundStarted())
        assertTrue(state.requestStart())
    }

    @Test
    fun 保留中の停止要求は再度の起動要求で取り消す() {
        state.requestStart()
        state.requestStop()

        assertFalse(state.requestStart())
        assertFalse(state.onForegroundStarted())
    }

    @Test
    fun foreground化の後の停止要求はすぐに通す() {
        state.requestStart()
        state.onForegroundStarted()

        assertTrue(state.requestStop())
        assertFalse(state.requestStop())
    }

    @Test
    fun 起動要求に失敗したら次の起動要求を通す() {
        state.requestStart()
        state.onStartRequestFailed()

        assertTrue(state.requestStart())
    }

    @Test
    fun 再起動の途中で届いた古いインスタンスの破棄では停止の保留をやめない() {
        state.requestStart()
        state.onForegroundStarted()
        state.requestStop()
        state.requestStart()

        state.onServiceDestroyed()

        assertFalse(state.requestStop())
        assertTrue(state.onForegroundStarted())
    }

    @Test
    fun 破棄されたら次の起動要求を通す() {
        state.requestStart()
        state.onForegroundStarted()

        state.onServiceDestroyed()

        assertTrue(state.requestStart())
    }
}
