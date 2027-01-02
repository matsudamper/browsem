package net.matsudamper.browser.feature.webapk

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.withResumed

/**
 * OS の確認画面を開く。
 * アプリが前面にない間は OS に起動を止められるため、ユーザーがアプリに戻るまで待ってから開く。
 */
internal class ForegroundActivityStarter(private val context: Context) {
    suspend fun start(intent: Intent) {
        ProcessLifecycleOwner.get().lifecycle.withResumed {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
