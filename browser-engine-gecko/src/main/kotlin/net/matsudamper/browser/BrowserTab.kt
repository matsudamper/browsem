package net.matsudamper.browser

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.WeakHashMap
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession

data class TabSecurityInfo(
    val isSecure: Boolean,
    val certificate: X509Certificate?,
)

/**
 * 現在生存しているブラウザタブの GeckoSession を弱参照で追跡する。
 * ランタイム設定変更後に既存ドキュメントを再読み込みする用途で使用する。
 */
object BrowserSessionRegistry {
    private val sessions = Collections.newSetFromMap(WeakHashMap<GeckoSession, Boolean>())

    internal fun register(session: GeckoSession) {
        synchronized(sessions) {
            sessions.add(session)
        }
    }

    fun reloadOpenSessions() {
        val snapshot = synchronized(sessions) {
            sessions.toList()
        }
        snapshot.forEach { session ->
            if (session.isOpen) {
                session.reload()
            }
        }
    }
}

@Stable
class BrowserTab(
    val tabId: String,
    val session: GeckoSession,
    val openerTabId: String?,
    currentUrl: String,
    sessionState: String,
    title: String,
    previewBitmap: ByteArray?,
    themeColor: Int? = null,
    pageZoomPercent: Int = DEFAULT_PAGE_ZOOM_PERCENT,
    private val onStateChanged: () -> Unit = {},
    private val onUrlChanged: (String, String) -> Unit = { _, _ -> },
    private val onSessionStateChanged: (String, String) -> Unit = { _, _ -> },
    private val onTitleChanged: (String, String) -> Unit = { _, _ -> },
    private val onPreviewBitmapChanged: (String, ByteArray?) -> Unit = { _, _ -> },
    private val onThemeColorChanged: (String, Int?) -> Unit = { _, _ -> },
    private val onPageZoomPercentChanged: (String, Int) -> Unit = { _, _ -> },
) {
    init {
        BrowserSessionRegistry.register(session)
    }

    private var currentUrlState by mutableStateOf(currentUrl)
    private var sessionStateState by mutableStateOf(sessionState)
    private var titleState by mutableStateOf(title)
    private var previewBitmapState: ByteArray? by mutableStateOf(previewBitmap)
    private var themeColorState: Int? by mutableStateOf(themeColor)
    private var pageZoomPercentState by mutableIntStateOf(pageZoomPercent)

    var currentUrl: String
        get() = currentUrlState
        set(value) {
            if (currentUrlState == value) return
            currentUrlState = value
            onStateChanged()
            onUrlChanged(tabId, value)
        }

    var sessionState: String
        get() = sessionStateState
        set(value) {
            if (sessionStateState == value) return
            sessionStateState = value
            onStateChanged()
            onSessionStateChanged(tabId, value)
        }

    var title: String
        get() = titleState
        set(value) {
            if (titleState == value) return
            titleState = value
            onStateChanged()
            onTitleChanged(tabId, value)
        }

    var previewBitmap: ByteArray?
        get() = previewBitmapState
        set(value) {
            if (previewBitmapState.contentEqualsNullable(value)) return
            previewBitmapState = value
            onStateChanged()
            onPreviewBitmapChanged(tabId, value)
        }

    var themeColor: Int?
        get() = themeColorState
        set(value) {
            if (themeColorState == value) return
            themeColorState = value
            onStateChanged()
            onThemeColorChanged(tabId, value)
        }

    // ページズーム倍率。タブ切替や BrowserTabScreenState の再生成後も維持する。
    var pageZoomPercent: Int
        get() = pageZoomPercentState
        set(value) {
            if (pageZoomPercentState == value) return
            pageZoomPercentState = value
            onStateChanged()
            onPageZoomPercentChanged(tabId, value)
        }

    // このタブが現在ページ内で「戻る」履歴を持つか（永続化は不要）。
    // GeckoBrowserTab がフォアグラウンドのとき onCanGoBackChanged で更新される。
    // リンクから開いたタブが未遷移(canGoBack=false)かどうかの判定に使用し、
    // その状態でのみ予測型バックで opener タブへ戻す。
    var canGoBack: Boolean by mutableStateOf(false)

    // ページのfavicon（ホーム追加時のアイコンに使用、永続化は不要）
    var faviconBitmap: Bitmap? by mutableStateOf(null)

    // 現在の接続のセキュリティ情報。サイトの設定画面での TLS 証明書確認に使用する（永続化は不要）
    var securityInfo: TabSecurityInfo? by mutableStateOf(null)

    // スクロール位置（永続化は不要）。BrowserTabScreenState がタブ切替で再生成されても
    // GeckoSession と同じ寿命を持つここで保持することで、復元タブのスクロール位置を維持する。
    // State 側にだけ持つと、復元直後は GeckoSession のスクロール位置が変化せず
    // onScrollChanged が発火しないため 0 のままとなり、PullToRefresh が誤発動する。
    var scrollY: Int by mutableIntStateOf(0)

    // フルページロード中かどうか。タブ切替で BrowserTabScreenState が再生成されても
    // ロード状態を維持し、再接続時に停止ボタンを正しく表示するために使う。
    var isPageLoading: Boolean = false

    // アプリを開く確認で開かないを選んだドメイン。タブ切替や画面回転で BrowserTabScreenState が
    // 再生成されても、同じタブでは確認を出し直さないためにここで保持する。
    val externalAppDeclinedDomains: MutableSet<String> = mutableSetOf()

    internal var pendingSessionState: String? by mutableStateOf(null)

    // onNewSession 経由で作成されたタブの初回ナビゲーション完了までの目印。
    // GeckoView が opener のコンテキスト付きで行う自動読み込みを restoreSession が
    // currentUrl の loadUri で上書きしないためのガード。実 URL への onLocationChange でクリアされる。
    internal var pendingInitialUrl: String? by mutableStateOf(null)

    // NavigationDelegate.onNewSession で作ったタブ。コンテキストメニューの
    // 「新しいタブで開く」とは区別し、子が生きている間 opener の JS を止めない。
    internal var openedViaNewSession: Boolean = false

    // 非表示でも setActive(true) を維持している opener。子タブ閉鎖時に解除する。
    internal var retainForLivePopup: Boolean = false

    // GeckoSession に active 状態の取得 API がないため、最後に指示した値を覚える。
    var isSessionActive: Boolean = false
        private set

    fun setSessionActive(active: Boolean) {
        session.setActive(active)
        isSessionActive = active
    }

    // セッションを別画面のタブへ引き渡したか。引き渡した後のセッションは引き渡し先のものなので、
    // この画面の終了で閉じてはいけない。
    internal var sessionHandedOff: Boolean = false

    // 初回読み込み時に referrer として送信する URL。コンテキストメニューの
    // 「新しいタブで開く」で、ホットリンク保護のあるサーバーが 403 を返さないように
    // 元ページの URL を引き継ぐために使用する。初回読み込みで消費される。
    internal var pendingReferrerUrl: String? = null

    // 初回ロードを GeckoView の Surface サイズ確定後まで遅延するための目印。
    // 未確定 viewport でロードすると ImageDocument の shrink-to-fit が誤計算されるため。
    // restoreSession で立ち、performInitialLoadIfPending で消費される。
    internal var pendingInitialLoad: Boolean = false

    // performInitialLoadIfPending が loadUri した URL。遅延初回ロードの
    // onLocationChange がユーザーの明示的ナビゲーションより後に到着した場合に
    // フィルタするための参照値として使う。
    internal var deferredInitialLoadUrl: String? = null

    // true の場合、deferredInitialLoadUrl に一致する次の onLocationChange を
    // 破棄する。performInitialLoadIfPending の loadUri が発行済みかつ、その後に
    // cancelPendingInitialLoad（明示的ナビゲーション）が呼ばれたときにセットされる。
    internal var shouldFilterDeferredLoad: Boolean = false

    // URL バーからの明示的なナビゲーション等で初回ロードの遅延実行をキャンセルする。
    // Surface サイズ確定後の performInitialLoadIfPending がホームページ URL で
    // 上書きすることを防ぐ。すでに loadUri が発行済みの場合は onLocationChange の
    // フィルタを有効化して、遅延到着する stale イベントが URL を上書きするのを防ぐ。
    fun cancelPendingInitialLoad() {
        pendingInitialLoad = false
        if (deferredInitialLoadUrl != null) {
            shouldFilterDeferredLoad = true
        }
    }

    /** 外部から渡された URL を開く。セッションがまだ開かれていなければ、復元するページの代わりに最初のページとして開く */
    fun openExternalUrl(url: String) {
        currentUrl = url
        if (session.isOpen) {
            cancelPendingInitialLoad()
            session.loadUri(url)
        } else {
            pendingSessionState = null
            sessionState = ""
        }
    }

    private val sessionDelegateHost = BrowserTabSessionDelegateHost(this)

    internal fun bindSessionDelegates() {
        sessionDelegateHost.bindToSession(session)
    }

    internal fun disposeSessionDelegates(cause: Throwable) {
        sessionDelegateHost.failPendingRequests(cause)
        sessionDelegateHost.detachUi()
    }

    /**
     * session.close() を about:blank へのナビゲーション完了後に遅延実行するよう登録する。
     * moz-extension:// ページを閉じる際に browser.storage.local の書き込みが完了するまで待つために使用する。
     */
    internal fun scheduleCloseOnBlankNavigation(action: () -> Unit) {
        sessionDelegateHost.scheduleCloseOnBlankNavigation(action)
    }

    fun attachSessionCallbacks(
        callbacks: BrowserSessionStateCallbacks,
        onOpenNewSessionRequest: (String) -> GeckoResult<GeckoSession>,
        onCloseRequest: (() -> Unit)? = null,
    ) {
        sessionDelegateHost.attachUi(
            callbacks = callbacks,
            onOpenNewSessionRequest = onOpenNewSessionRequest,
            onCloseRequest = onCloseRequest,
        )
    }

    /**
     * flush 後の受信を300ms待ち、受信済みなら最新世代の文字列化完了まで最大5秒待つ。
     * 上限到達・タブ破棄時は、その時点で反映済みの状態を返す。
     */
    suspend fun flushAndCaptureSessionState(): String = sessionDelegateHost.flushAndCaptureSessionState()

    fun detachSessionCallbacks() {
        sessionDelegateHost.detachUi()
    }

    fun clearPageLoadingState() {
        sessionDelegateHost.clearPageLoadingState()
    }

    internal fun initHistoryFromSessionState(sessionState: GeckoSession.SessionState) {
        sessionDelegateHost.initHistoryCache(sessionState)
    }
}

const val DEFAULT_PAGE_ZOOM_PERCENT = 100

private fun ByteArray?.contentEqualsNullable(other: ByteArray?): Boolean {
    return when {
        this === other -> true
        this == null || other == null -> false
        else -> this.contentEquals(other)
    }
}
