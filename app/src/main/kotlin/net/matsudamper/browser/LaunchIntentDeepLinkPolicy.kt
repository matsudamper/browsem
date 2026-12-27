package net.matsudamper.browser

import android.content.Intent

/**
 * onCreate に届いた Intent を新規タブ要求として処理してよいかを判定する。
 *
 * OS は Activity を作り直すときと Recents からタスクを起動し直すときに、過去の Intent を渡し直す。
 * Intent に付けた印はプロセス終了後の復元で失われるため、渡し直しかどうかで処理済みを見分ける。
 */
internal object LaunchIntentDeepLinkPolicy {
    fun shouldDispatch(
        isActivityRecreated: Boolean,
        intentFlags: Int,
    ): Boolean {
        if (isActivityRecreated) return false
        return intentFlags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0
    }
}
