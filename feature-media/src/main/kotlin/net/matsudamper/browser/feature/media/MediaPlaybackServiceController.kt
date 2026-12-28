package net.matsudamper.browser.feature.media

import android.content.Context
import android.content.Intent
import android.util.Log

internal object MediaPlaybackServiceController {
    private val startStopState = MediaPlaybackServiceStartStopState()

    fun start(context: Context) {
        if (!startStopState.requestStart()) {
            Log.d(TAG, "start: skip already requested")
            MediaTraceLog.d("CTL start skip alreadyRequested=true")
            return
        }
        val appContext = context.applicationContext
        val intent = Intent(appContext, MediaPlaybackService::class.java)
        Log.d(TAG, "start: request startForegroundService")
        MediaTraceLog.d("CTL start request")
        runCatching {
            appContext.startForegroundService(intent)
        }.onFailure {
            startStopState.onStartRequestFailed()
            Log.e(TAG, "startForegroundService failed", it)
            MediaTraceLog.d("CTL start failed error=${it.javaClass.simpleName}")
        }
    }

    fun stop(context: Context) {
        if (!startStopState.requestStop()) {
            Log.d(TAG, "stop: skip stopService (not started or awaiting foreground)")
            MediaTraceLog.d("CTL stop skip")
            return
        }
        Log.d(TAG, "stop: request stopService")
        MediaTraceLog.d("CTL stop request")
        context.applicationContext.stopService(Intent(context, MediaPlaybackService::class.java))
    }

    /** @return 起動中に停止要求が来ていて、サービス自身が停止すべきなら true */
    fun onForegroundStarted(): Boolean {
        return startStopState.onForegroundStarted()
    }

    fun onServiceDestroyed() {
        Log.d(TAG, "onServiceDestroyed")
        MediaTraceLog.d("CTL serviceDestroyed")
        startStopState.onServiceDestroyed()
    }

    private const val TAG = "MediaPlaybackCtl"
}
