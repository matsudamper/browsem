package net.matsudamper.browser.feature.media

/**
 * startForegroundService() から startForeground() までの間に stopService() を呼ぶと
 * システムが ForegroundServiceDidNotStartInTimeException でプロセスを落とすため、
 * その間に来た停止要求は foreground 化が済むまで保留する。
 */
internal class MediaPlaybackServiceStartStopState {
    private var phase = Phase.Stopped
    private var stopPendingUntilForeground = false

    /** @return startForegroundService() を呼ぶ必要があれば true */
    @Synchronized
    fun requestStart(): Boolean {
        stopPendingUntilForeground = false
        if (phase != Phase.Stopped) return false
        phase = Phase.AwaitingForeground
        return true
    }

    @Synchronized
    fun onStartRequestFailed() {
        phase = Phase.Stopped
        stopPendingUntilForeground = false
    }

    /** @return stopService() を今すぐ呼んでよければ true */
    @Synchronized
    fun requestStop(): Boolean {
        return when (phase) {
            Phase.Stopped -> false

            Phase.AwaitingForeground -> {
                stopPendingUntilForeground = true
                false
            }

            Phase.Foreground -> {
                phase = Phase.Stopped
                true
            }
        }
    }

    /** @return 保留していた停止要求があり、サービス自身が停止すべきなら true */
    @Synchronized
    fun onForegroundStarted(): Boolean {
        if (stopPendingUntilForeground) {
            stopPendingUntilForeground = false
            phase = Phase.Stopped
            return true
        }
        phase = Phase.Foreground
        return false
    }

    @Synchronized
    fun onServiceDestroyed() {
        // foreground 化を待っている間に届く破棄は、直前に止めた古いインスタンスのもの
        if (phase == Phase.AwaitingForeground) return
        phase = Phase.Stopped
    }

    private enum class Phase {
        Stopped,
        AwaitingForeground,
        Foreground,
    }
}
