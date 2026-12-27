package net.matsudamper.browser

import android.app.Activity
import android.content.Intent
import java.util.UUID
import net.matsudamper.browser.data.ProfileId
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession

/**
 * `window.open` の要求をカスタムタブとして開く。
 *
 * 未 open の [GeckoSession] を Gecko へ返し、同じセッションを [WindowOpenHandoffStore] 経由で
 * [CustomTabActivity] へ渡す。セッションを開いて読み込むのは Gecko 側の役目で、opener 関係も
 * そこで張られるため、アプリ側から open や loadUri をしてはいけない。
 *
 * 引き渡した子は opener のタブ一覧に並ばず、タブ一覧の変化も起きない。opener が背面へ回る前に
 * 保持へ切り替えるため、ここで明示的に再判定する。
 *
 * @param startCustomTab 引き渡しトークンを載せて [CustomTabActivity] を起動する。
 *   コールバック内で opener の GeckoView が外れるのを避けるため、起動は次のメッセージへ回すこと。
 *   詳細は [WindowOpenSessionPolicy] を参照。
 */
internal class WindowOpenCustomTabLauncher(
    private val browserTabController: BrowserTabController,
    private val browserSessionLifecycleController: BrowserSessionLifecycleController,
    private val startCustomTab: (handoffToken: String) -> Unit,
) {
    fun open(uri: String, openerTabId: String): GeckoSession {
        val profileId = browserTabController.findTab(openerTabId)?.let { opener ->
            ProfileId.fromGeckoContextId(opener.session.settings.contextId)
        } ?: browserTabController.activeProfileId
        return openWithProfile(
            uri = uri,
            openerTabId = openerTabId,
            profileId = profileId,
        )
    }

    /**
     * ポップアップは opener と同じ contextId で開く。
     * 載る前の連鎖した window.open では opener がまだタブ一覧に無いため、プロファイルを明示して渡す。
     */
    private fun openWithProfile(
        uri: String,
        openerTabId: String,
        profileId: ProfileId,
    ): GeckoSession {
        val session = browserTabController.createSessionForProfile(profileId)
        // 渡した先のタブ ID をここで決める。載る前にさらに window.open が来た場合、その子の
        // opener はこのセッションであって、こちらの opener ではない。
        val handedOffTabId = UUID.randomUUID().toString()
        val holdingDelegate = WindowOpenHandoffHoldingDelegate(
            onChainedWindowOpen = { chainedUri ->
                openWithProfile(
                    uri = chainedUri,
                    openerTabId = handedOffTabId,
                    profileId = profileId,
                )
            },
        )
        holdingDelegate.bindTo(session)
        val token = WindowOpenHandoffStore.store(
            session = session,
            initialUrl = uri,
            tabId = handedOffTabId,
            openerTabId = openerTabId,
            holdingDelegate = holdingDelegate,
        )
        browserSessionLifecycleController.retainOpenersOfLivePopups(
            tabs = browserTabController.tabs,
            selectedTabId = browserTabController.selectedTabId,
        )
        startCustomTab(token)
        return session
    }
}

/**
 * [WindowOpenCustomTabLauncher] が発行した引き渡しトークンでカスタムタブを起動する。
 * コールバック内で opener の GeckoView が外れるのを避けるため、起動は次のメッセージへ回す。
 */
internal fun Activity.startCustomTabForWindowOpen(handoffToken: String) {
    WindowOpenSessionPolicy.postToMain {
        startActivity(
            Intent(this, CustomTabActivity::class.java).apply {
                putExtra(WindowOpenHandoffStore.EXTRA_HANDOFF_TOKEN, handoffToken)
            },
        )
    }
}

/**
 * セッションを Gecko へ返してから、起動先の画面がタブへ載せて本来の delegate を張るまでの間に
 * 届くイベントを受け止める。この間は delegate が無いため、ポップアップの自己終了や、さらに
 * ポップアップを開く要求が握り潰される。
 *
 * タブに載ると `bindToSession` が delegate を差し替えるので、役目はそこまで。
 */
internal class WindowOpenHandoffHoldingDelegate(
    private val onChainedWindowOpen: (String) -> GeckoSession,
) : GeckoSession.ContentDelegate, GeckoSession.NavigationDelegate {
    /** タブへ載る前に `window.close` が呼ばれたか。載せた直後に画面を閉じるために使う。 */
    var isCloseRequested: Boolean = false
        private set

    /**
     * タブへ載る前に遷移が済んだ場合の遷移先。過去の onLocationChange は新しい delegate へ
     * 再送されないため、ここで覚えておかないとタブの URL が要求時のまま食い違う。
     */
    var latestLocation: String? = null
        private set

    fun bindTo(session: GeckoSession) {
        session.contentDelegate = this
        session.navigationDelegate = this
    }

    override fun onCloseRequest(session: GeckoSession) {
        isCloseRequested = true
        // 載る前に閉じたポップアップのために opener を保持し続ける必要はない
        HandedOffPopupRegistry.unregister(session)
    }

    override fun onLocationChange(
        session: GeckoSession,
        url: String?,
        perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
        hasUserGesture: Boolean,
    ) {
        if (url.isNullOrBlank() || url == "about:blank") return
        latestLocation = url
    }

    override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
        return GeckoResult.fromValue(onChainedWindowOpen(uri))
    }
}
