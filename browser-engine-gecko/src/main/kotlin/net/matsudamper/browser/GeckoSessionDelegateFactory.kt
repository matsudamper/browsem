package net.matsudamper.browser

import android.os.Handler
import android.os.Looper
import android.util.Log
import net.matsudamper.browser.camera.selectVideoSource
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.TranslationsController
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse

interface BrowserSessionStateCallbacks {
    fun onCanGoBackChanged(value: Boolean)
    fun onCanGoForwardChanged(value: Boolean)
    fun onLoadError(uri: String?, error: WebRequestError)
    fun onLocationChange(url: String)
    fun onTitleChange(title: String)
    fun onContextMenu(element: GeckoSession.ContentDelegate.ContextElement)
    fun onRenderReady()

    /** surface の差し替え後にコンポジタが最初のフレームを描いたときに呼ばれる */
    fun onFirstComposite()
    fun onPreviewCaptureReady()
    fun onExternalResponse(response: WebResponse)
    fun onSessionStateChange(sessionState: GeckoSession.SessionState)
    fun onPageStart(url: String)
    fun onPageStop(success: Boolean)
    fun onPageLoadingChanged(value: Boolean)
    fun onWebAppManifest(manifest: JSONObject)
    fun onTranslationStateChange(
        translationState: TranslationsController.SessionTranslation.TranslationState?,
    )
    fun onScrollChanged(scrollY: Int)

    /**
     * GeckoView のコンテンツプロセスがクラッシュ／OSに kill された直後に呼ばれる。
     * GeckoSession はこの時点で isOpen=false の使用不能状態になる。
     */
    fun onSessionClosedUnexpectedly()
    fun onLoadRequest(
        request: GeckoSession.NavigationDelegate.LoadRequest,
    ): GeckoResult<AllowOrDeny>?

    /** iframe など、トップレベル以外のフレームからの遷移要求 */
    fun onSubframeLoadRequest(
        request: GeckoSession.NavigationDelegate.LoadRequest,
    ): GeckoResult<AllowOrDeny>?
    fun onHistoryStateChange(items: List<HistoryStateItem>, currentIndex: Int)
    fun onAndroidPermissionsRequest(
        permissions: Array<String>?,
        onGrant: () -> Unit,
        onReject: () -> Unit,
    )
    fun onMediaPermissionRequest(
        uri: String,
        hasVideo: Boolean,
        hasAudio: Boolean,
        onResult: (grantVideo: Boolean, grantAudio: Boolean) -> Unit,
    )
    fun onGeolocationPermissionRequest(
        uri: String?,
        onResult: (allow: Boolean) -> Unit,
    )
    fun onAutoplayPermissionRequest(
        uri: String?,
        onResult: (allow: Boolean) -> Unit,
    )
    fun onFullScreen(fullScreen: Boolean)
    fun onCameraRecordingChanged(isRecording: Boolean)
}

data class HistoryStateItem(val uri: String, val title: String)

data class GeckoSessionDelegateBundle(
    val permissionDelegate: GeckoSession.PermissionDelegate,
    val navigationDelegate: GeckoSession.NavigationDelegate,
    val contentDelegate: GeckoSession.ContentDelegate,
    val progressDelegate: GeckoSession.ProgressDelegate,
    val translationsDelegate: TranslationsController.SessionTranslation.Delegate,
    val scrollDelegate: GeckoSession.ScrollDelegate,
    val mediaDelegate: GeckoSession.MediaDelegate,
)

fun createGeckoSessionDelegateBundle(
    callbacks: BrowserSessionStateCallbacks,
    browserTab: BrowserTab,
    onOpenNewSessionRequest: (String) -> GeckoResult<GeckoSession>,
    onCloseRequest: (() -> Unit)? = null,
): GeckoSessionDelegateBundle {
    return GeckoSessionDelegateBundle(
        permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int> {
                Log.d(
                    "BrowserTabPermission",
                    "onContentPermissionRequest: permission=${perm.permission}, uri=${perm.uri}",
                )
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE) {
                    // 消音メディアは音が出ず邪魔にならないため、自動再生を許可する
                    Log.d("BrowserTabPermission", "inaudible autoplay permission allowed")
                    return GeckoResult.fromValue(
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW,
                    )
                }
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE) {
                    // 音声付きメディアの勝手な自動再生を防ぐため、サイトごとの設定で判断する。
                    // 拒否してもユーザー操作による再生はブロックされない。
                    val result = GeckoResult<Int>()
                    callbacks.onAutoplayPermissionRequest(perm.uri) { allow ->
                        Log.d("BrowserTabPermission", "audible autoplay permission allow=$allow")
                        result.complete(
                            if (allow) {
                                GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                            } else {
                                // GeckoView は応答をパーミッションマネージャへ永続化するため、
                                // DENY だと後でサイト設定を「許可」へ変えてもこのデリゲートが
                                // 呼ばれなくなる恐れがある。永続化されても「確認する」のままに
                                // なる PROMPT で拒否する（位置情報と同じ理由）。
                                // Gecko は ALLOW 以外を拒否として扱うため自動再生はブロックされる
                                GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT
                            },
                        )
                    }
                    return result
                }
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION) {
                    // モック/拒否はコンテンツスクリプトが処理する。Gecko 本体の位置情報へ
                    // 到達するのは「実際の位置情報」設定時のみ許可する
                    Log.d("BrowserTabPermission", "geolocation permission delegated to site settings")
                    val result = GeckoResult<Int>()
                    callbacks.onGeolocationPermissionRequest(perm.uri) { allow ->
                        result.complete(
                            if (allow) {
                                GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                            } else {
                                // DENY は Gecko に永続化され、後で「実際の位置情報」へ変更しても
                                // このデリゲートが呼ばれなくなるため、永続化されない PROMPT で拒否する
                                GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT
                            },
                        )
                    }
                    return result
                }
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION) {
                    Log.d("BrowserTabPermission", "desktop notification denied")
                    return GeckoResult.fromValue(
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY,
                    )
                }
                Log.d("BrowserTabPermission", "non-notification permission prompted")
                return GeckoResult.fromValue(
                    GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT,
                )
            }

            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<out String>?,
                callback: GeckoSession.PermissionDelegate.Callback,
            ) {
                Log.d(
                    "BrowserTabPermission",
                    "onAndroidPermissionsRequest: permissions=${permissions?.toList()}",
                )
                callbacks.onAndroidPermissionsRequest(
                    permissions = if (permissions != null) arrayOf(*permissions) else null,
                    onGrant = { callback.grant() },
                    onReject = { callback.reject() },
                )
            }

            // getUserMedia のデバイス選択。デフォルト実装は reject するため、
            // 未実装だと Android パーミッションを許可してもマイク・カメラが拒否される。
            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) {
                Log.d(
                    "BrowserTabPermission",
                    "onMediaPermissionRequest: uri=$uri, " +
                        "video=${video?.map { it.name }}, audio=${audio?.map { it.name }}",
                )
                val videoSource = selectVideoSource(video.orEmpty().toList())
                val audioSource = audio?.firstOrNull()
                if (videoSource == null && audioSource == null) {
                    callback.reject()
                    return
                }
                // カメラ・マイクの可否はサイトごとの設定に基づいて UI 層で判断する
                callbacks.onMediaPermissionRequest(
                    uri = uri,
                    hasVideo = videoSource != null,
                    hasAudio = audioSource != null,
                    onResult = { grantVideo, grantAudio ->
                        val grantedVideo = videoSource.takeIf { grantVideo }
                        val grantedAudio = audioSource.takeIf { grantAudio }
                        if (grantedVideo == null && grantedAudio == null) {
                            callback.reject()
                        } else {
                            callback.grant(grantedVideo, grantedAudio)
                        }
                    },
                )
            }
        },
        navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, value: Boolean) {
                callbacks.onCanGoBackChanged(value)
            }

            override fun onCanGoForward(session: GeckoSession, value: Boolean) {
                callbacks.onCanGoForwardChanged(value)
            }

            override fun onNewSession(
                session: GeckoSession,
                uri: String,
            ): GeckoResult<GeckoSession> {
                return onOpenNewSessionRequest(uri)
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError,
            ): GeckoResult<String>? {
                callbacks.onLoadError(uri, error)
                return null
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                return callbacks.onLoadRequest(request)
            }

            override fun onSubframeLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                return callbacks.onSubframeLoadRequest(request)
            }

            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                // javascript: URI は injectViewportZoom の loadUri 呼び出しが発火するため無視する。
                if (url?.startsWith("javascript:") == true) return
                // onNewSession 経由タブのナビゲーション完了時に pendingInitialUrl をクリア。
                // GeckoView は about:blank の後に実 URL を発火するため、実 URL の発火でクリアする。
                if (url != null && url != "about:blank") {
                    browserTab.pendingInitialUrl = null
                }
                callbacks.onLocationChange(url.orEmpty())
            }
        },
        contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                callbacks.onTitleChange(title.orEmpty())
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement,
            ) {
                callbacks.onContextMenu(element)
            }

            override fun onCloseRequest(session: GeckoSession) {
                onCloseRequest?.invoke()
            }

            override fun onFirstContentfulPaint(session: GeckoSession) {
                callbacks.onRenderReady()
                callbacks.onPreviewCaptureReady()
            }

            override fun onFirstComposite(session: GeckoSession) {
                callbacks.onFirstComposite()
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                callbacks.onExternalResponse(response)
            }

            override fun onWebAppManifest(session: GeckoSession, manifest: JSONObject) {
                callbacks.onWebAppManifest(manifest)
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                callbacks.onFullScreen(fullScreen)
            }

            override fun onCrash(session: GeckoSession) {
                Log.w("BrowserTabContent", "onCrash: コンテンツプロセスがクラッシュしました")
                callbacks.onSessionClosedUnexpectedly()
            }

            override fun onKill(session: GeckoSession) {
                Log.w("BrowserTabContent", "onKill: コンテンツプロセスが終了させられました")
                callbacks.onSessionClosedUnexpectedly()
            }
        },
        progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onSessionStateChange(
                session: GeckoSession,
                sessionState: GeckoSession.SessionState,
            ) {
                callbacks.onSessionStateChange(sessionState)
            }

            override fun onPageStart(session: GeckoSession, url: String) {
                browserTab.securityInfo = null
                callbacks.onPageStart(url)
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                callbacks.onPageStop(success)
            }

            override fun onSecurityChange(
                session: GeckoSession,
                securityInfo: GeckoSession.ProgressDelegate.SecurityInformation,
            ) {
                browserTab.securityInfo = TabSecurityInfo(
                    isSecure = securityInfo.isSecure,
                    certificate = securityInfo.certificate,
                )
            }
        },
        translationsDelegate = object : TranslationsController.SessionTranslation.Delegate {
            override fun onTranslationStateChange(
                session: GeckoSession,
                translationState: TranslationsController.SessionTranslation.TranslationState?,
            ) {
                callbacks.onTranslationStateChange(translationState)
            }
        },
        scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(
                session: GeckoSession,
                scrollX: Int,
                scrollY: Int,
            ) {
                callbacks.onScrollChanged(scrollY)
            }
        },
        mediaDelegate = object : GeckoSession.MediaDelegate {
            override fun onRecordingStatusChanged(
                session: GeckoSession,
                devices: Array<out GeckoSession.MediaDelegate.RecordingDevice>,
            ) {
                callbacks.onCameraRecordingChanged(
                    devices.any { it.type == GeckoSession.MediaDelegate.RecordingDevice.Type.CAMERA },
                )
            }
        },
    )
}

internal class BrowserTabSessionDelegateHost(
    private val browserTab: BrowserTab,
) {
    private val lock = Any()
    private val sessionStateWriter = SessionStateWriter(browserTab)
    private var callbacks: BrowserSessionStateCallbacks? = null
    private var onOpenNewSessionRequest: ((String) -> GeckoResult<GeckoSession>)? = null
    private var onCloseRequest: (() -> Unit)? = null
    private val pendingNewSessionRequests = ArrayDeque<PendingNewSessionRequest>()

    // about:blank ナビゲーション完了時に実行するクローズ処理
    // disposeSessionDelegates 後に session.close() を遅延させるために使用
    private var pendingCloseAction: (() -> Unit)? = null

    // Looper への依存を生成時に持ち込まないよう、遅延クローズを使うときだけ用意する。
    private val closeTimeoutHandler by lazy { Handler(Looper.getMainLooper()) }

    fun scheduleCloseOnBlankNavigation(action: () -> Unit) {
        synchronized(lock) {
            pendingCloseAction = action
        }
        // コンテンツプロセスの死亡や beforeunload により about:blank へ遷移できないと
        // セッションが開いたまま残るため、上限時間を過ぎたら強制的に閉じる。
        closeTimeoutHandler.postDelayed(
            { takePendingCloseAction()?.invoke() },
            BLANK_NAVIGATION_CLOSE_TIMEOUT_MS,
        )
    }

    /** クローズ処理は about:blank 到達とタイムアウトの早い方だけが実行する。 */
    private fun takePendingCloseAction(): (() -> Unit)? {
        return synchronized(lock) {
            pendingCloseAction.also { pendingCloseAction = null }
        }
    }

    // タブ切り替え時にUI側コールバックが再生成されるため、最新のナビゲーション状態をキャッシュして
    // attachUi 時にリプレイする
    private var cachedCanGoBack: Boolean = false
    private var cachedCanGoForward: Boolean = false
    private var cachedHistoryItems: List<HistoryStateItem> = listOf()
    private var cachedHistoryCurrentIndex: Int = -1

    // UI未接続中に届いた window.close を失わないように覚えておき、attachUi 時にリプレイする。
    // タブ生成から UI 接続までの間に自己終了するポップアップが閉じないまま残るのを防ぐ。
    private var hasPendingCloseRequest: Boolean = false

    // UI未接続中に届いた manifest を失わないようにキャッシュする。
    // onPageStart でクリアし、attachUi 時にリプレイする。
    private var cachedWebAppManifest: JSONObject? = null
    private var cachedIsPageLoading: Boolean = false
    private var cachedFullScreen: Boolean = false
    private var cachedIsCameraRecording: Boolean = false

    private val delegateBundle = createGeckoSessionDelegateBundle(
        callbacks = object : BrowserSessionStateCallbacks {
            override fun onCanGoBackChanged(value: Boolean) {
                synchronized(lock) { cachedCanGoBack = value }
                currentCallbacks()?.onCanGoBackChanged(value)
            }

            override fun onCanGoForwardChanged(value: Boolean) {
                synchronized(lock) { cachedCanGoForward = value }
                currentCallbacks()?.onCanGoForwardChanged(value)
            }

            override fun onLoadError(uri: String?, error: WebRequestError) {
                currentCallbacks()?.onLoadError(uri, error)
            }

            override fun onLocationChange(url: String) {
                if (url.startsWith("javascript:")) return
                // 遅延初回ロード (performInitialLoadIfPending) が発行した loadUri の
                // onLocationChange が、明示的ナビゲーション (onUrlSubmit 等) より遅れて
                // 到着すると URL が上書きされる。フィルタが有効な場合は破棄する。
                if (browserTab.shouldFilterDeferredLoad) {
                    val deferredUrl = browserTab.deferredInitialLoadUrl
                    if (deferredUrl != null &&
                        url.trimEnd('/') == deferredUrl.trimEnd('/')
                    ) {
                        browserTab.shouldFilterDeferredLoad = false
                        browserTab.deferredInitialLoadUrl = null
                        return
                    }
                }
                if (!(url == "about:blank" && browserTab.currentUrl != "about:blank")) {
                    browserTab.currentUrl = url
                }
                if (url.isNotBlank() && url != "about:blank") {
                    browserTab.pendingInitialUrl = null
                }
                // about:blank へのナビゲーション完了時にクローズ処理を実行する
                // (拡張機能の設定ページを閉じる際に browser.storage.local 書き込みを待つため)
                if (url == "about:blank") {
                    takePendingCloseAction()?.invoke()
                }
                currentCallbacks()?.onLocationChange(url)
            }

            override fun onTitleChange(title: String) {
                browserTab.title = title
                currentCallbacks()?.onTitleChange(title)
            }

            override fun onContextMenu(element: GeckoSession.ContentDelegate.ContextElement) {
                currentCallbacks()?.onContextMenu(element)
            }

            override fun onRenderReady() {
                currentCallbacks()?.onRenderReady()
            }

            override fun onFirstComposite() {
                currentCallbacks()?.onFirstComposite()
            }

            override fun onPreviewCaptureReady() {
                currentCallbacks()?.onPreviewCaptureReady()
            }

            override fun onExternalResponse(response: WebResponse) {
                currentCallbacks()?.onExternalResponse(response)
            }

            override fun onSessionStateChange(sessionState: GeckoSession.SessionState) {
                sessionStateWriter.update(sessionState)
                currentCallbacks()?.onSessionStateChange(sessionState)
            }

            override fun onPageStart(url: String) {
                synchronized(lock) {
                    cachedWebAppManifest = null
                    cachedIsPageLoading = true
                }
                browserTab.isPageLoading = true
                currentCallbacks()?.onPageLoadingChanged(true)
                currentCallbacks()?.onPageStart(url)
            }

            override fun onPageStop(success: Boolean) {
                synchronized(lock) { cachedIsPageLoading = false }
                browserTab.isPageLoading = false
                currentCallbacks()?.onPageLoadingChanged(false)
                currentCallbacks()?.onPageStop(success)
            }

            override fun onPageLoadingChanged(value: Boolean) {
                currentCallbacks()?.onPageLoadingChanged(value)
            }

            override fun onWebAppManifest(manifest: JSONObject) {
                synchronized(lock) { cachedWebAppManifest = manifest }
                currentCallbacks()?.onWebAppManifest(manifest)
            }

            override fun onTranslationStateChange(
                translationState: TranslationsController.SessionTranslation.TranslationState?,
            ) {
                currentCallbacks()?.onTranslationStateChange(translationState)
            }

            override fun onScrollChanged(scrollY: Int) {
                currentCallbacks()?.onScrollChanged(scrollY)
            }

            override fun onSessionClosedUnexpectedly() {
                // セッションが使用不能になった時点の canGoBack/canGoForward は無効な値のため、
                // 復元完了を待たずに即 false へ戻す。これをしないと PredictiveBackHandler が
                // canGoBack=true のまま固まり、閉じたセッションへの goBack() が no-op になって
                // バックボタンでアプリを終了できなくなる。
                synchronized(lock) {
                    cachedCanGoBack = false
                    cachedCanGoForward = false
                    cachedIsPageLoading = false
                }
                browserTab.isPageLoading = false
                currentCallbacks()?.onPageLoadingChanged(false)
                currentCallbacks()?.onCanGoBackChanged(false)
                currentCallbacks()?.onCanGoForwardChanged(false)
                currentCallbacks()?.onSessionClosedUnexpectedly()
            }

            override fun onLoadRequest(
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                return currentCallbacks()?.onLoadRequest(request)
            }

            override fun onSubframeLoadRequest(
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny>? {
                return currentCallbacks()?.onSubframeLoadRequest(request)
            }

            override fun onHistoryStateChange(items: List<HistoryStateItem>, currentIndex: Int) {
                // bindToSession で設定する historyDelegate 経由で呼ばれるため、ここでは何もしない
            }

            override fun onAndroidPermissionsRequest(
                permissions: Array<String>?,
                onGrant: () -> Unit,
                onReject: () -> Unit,
            ) {
                val cb = currentCallbacks()
                if (cb != null) {
                    cb.onAndroidPermissionsRequest(permissions, onGrant, onReject)
                } else {
                    onReject()
                }
            }

            override fun onMediaPermissionRequest(
                uri: String,
                hasVideo: Boolean,
                hasAudio: Boolean,
                onResult: (grantVideo: Boolean, grantAudio: Boolean) -> Unit,
            ) {
                val cb = currentCallbacks()
                if (cb != null) {
                    cb.onMediaPermissionRequest(uri, hasVideo, hasAudio, onResult)
                } else {
                    onResult(false, false)
                }
            }

            override fun onGeolocationPermissionRequest(
                uri: String?,
                onResult: (allow: Boolean) -> Unit,
            ) {
                val cb = currentCallbacks()
                if (cb != null) {
                    cb.onGeolocationPermissionRequest(uri, onResult)
                } else {
                    onResult(false)
                }
            }

            override fun onAutoplayPermissionRequest(
                uri: String?,
                onResult: (allow: Boolean) -> Unit,
            ) {
                val cb = currentCallbacks()
                if (cb != null) {
                    cb.onAutoplayPermissionRequest(uri, onResult)
                } else {
                    onResult(false)
                }
            }

            override fun onFullScreen(fullScreen: Boolean) {
                synchronized(lock) { cachedFullScreen = fullScreen }
                currentCallbacks()?.onFullScreen(fullScreen)
            }

            override fun onCameraRecordingChanged(isRecording: Boolean) {
                synchronized(lock) { cachedIsCameraRecording = isRecording }
                currentCallbacks()?.onCameraRecordingChanged(isRecording)
            }
        },
        browserTab = browserTab,
        onOpenNewSessionRequest = { uri ->
            resolveNewSession(uri)
        },
        onCloseRequest = {
            val handler = synchronized(lock) {
                onCloseRequest.also { if (it == null) hasPendingCloseRequest = true }
            }
            handler?.invoke()
        },
    )

    fun bindToSession(session: GeckoSession) {
        session.permissionDelegate = delegateBundle.permissionDelegate
        session.navigationDelegate = delegateBundle.navigationDelegate
        session.contentDelegate = delegateBundle.contentDelegate
        session.progressDelegate = delegateBundle.progressDelegate
        session.translationsSessionDelegate = delegateBundle.translationsDelegate
        session.scrollDelegate = delegateBundle.scrollDelegate
        session.mediaDelegate = delegateBundle.mediaDelegate
        session.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onHistoryStateChange(
                session: GeckoSession,
                historyList: GeckoSession.HistoryDelegate.HistoryList,
            ) {
                val items = historyList.map { item ->
                    HistoryStateItem(
                        uri = item.uri.orEmpty(),
                        title = item.title.orEmpty(),
                    )
                }
                val currentIndex = historyList.currentIndex
                synchronized(lock) {
                    cachedHistoryItems = items
                    cachedHistoryCurrentIndex = currentIndex
                }
                currentCallbacks()?.onHistoryStateChange(items, currentIndex)
            }
        }
    }

    fun attachUi(
        callbacks: BrowserSessionStateCallbacks,
        onOpenNewSessionRequest: (String) -> GeckoResult<GeckoSession>,
        onCloseRequest: (() -> Unit)? = null,
    ) {
        val canGoBack: Boolean
        val canGoForward: Boolean
        val historyItems: List<HistoryStateItem>
        val historyCurrentIndex: Int
        val webAppManifest: JSONObject?
        val fullScreen: Boolean
        val isCameraRecording: Boolean
        val isPageLoading: Boolean
        val pendingCloseRequest: Boolean
        synchronized(lock) {
            this.callbacks = callbacks
            this.onOpenNewSessionRequest = onOpenNewSessionRequest
            this.onCloseRequest = onCloseRequest
            canGoBack = cachedCanGoBack
            canGoForward = cachedCanGoForward
            historyItems = cachedHistoryItems
            historyCurrentIndex = cachedHistoryCurrentIndex
            webAppManifest = cachedWebAppManifest
            fullScreen = cachedFullScreen
            isCameraRecording = cachedIsCameraRecording
            isPageLoading = cachedIsPageLoading
            pendingCloseRequest = hasPendingCloseRequest
            hasPendingCloseRequest = false
        }
        // GeckoSession はナビゲーション状態が変わらない限り onCanGoBack/onCanGoForward を再発火しないため、
        // キャッシュ済みの値をリプレイして UI 側の状態を同期する
        callbacks.onCanGoBackChanged(canGoBack)
        callbacks.onCanGoForwardChanged(canGoForward)
        callbacks.onPageLoadingChanged(isPageLoading)
        if (historyItems.isNotEmpty()) {
            callbacks.onHistoryStateChange(historyItems, historyCurrentIndex)
        }
        // UI未接続中に届いた manifest もリプレイして Add to Home で利用できるようにする
        if (webAppManifest != null) {
            callbacks.onWebAppManifest(webAppManifest)
        }
        callbacks.onFullScreen(fullScreen)
        callbacks.onCameraRecordingChanged(isCameraRecording)
        flushPendingRequests()
        if (pendingCloseRequest) {
            onCloseRequest?.invoke()
        }
    }

    /** SessionState から履歴キャッシュを初期化する（セッション復元時に呼ぶ） */
    fun initHistoryCache(sessionState: GeckoSession.SessionState) {
        val items = sessionState.map { item ->
            HistoryStateItem(uri = item.uri.orEmpty(), title = item.title.orEmpty())
        }
        val currentIndex = sessionState.currentIndex
        synchronized(lock) {
            cachedHistoryItems = items
            cachedHistoryCurrentIndex = currentIndex
        }
        currentCallbacks()?.onHistoryStateChange(items, currentIndex)
    }

    fun detachUi() {
        synchronized(lock) {
            callbacks = null
            onOpenNewSessionRequest = null
            onCloseRequest = null
        }
    }

    /** stop() 等で onPageStop が発火しない場合にロード状態を解除する */
    internal fun clearPageLoadingState() {
        synchronized(lock) { cachedIsPageLoading = false }
        browserTab.isPageLoading = false
    }

    suspend fun flushAndCaptureSessionState(): String = sessionStateWriter.flushAndCapture()

    fun failPendingRequests(cause: Throwable) {
        sessionStateWriter.close()
        val newSessions: List<PendingNewSessionRequest>
        synchronized(lock) {
            newSessions = pendingNewSessionRequests.toList()
            pendingNewSessionRequests.clear()
        }
        newSessions.forEach { pending ->
            pending.result.completeExceptionally(cause)
        }
    }

    private fun resolveNewSession(uri: String): GeckoResult<GeckoSession> {
        val handler = synchronized(lock) {
            onOpenNewSessionRequest
        }
        if (handler != null) {
            return runCatching {
                handler(uri)
            }.getOrElse { error ->
                GeckoResult.fromException(error)
            }
        }
        return GeckoResult<GeckoSession>().also { result ->
            synchronized(lock) {
                pendingNewSessionRequests.addLast(PendingNewSessionRequest(uri, result))
            }
        }
    }

    private fun flushPendingRequests() {
        flushPendingNewSessionRequests()
    }

    private fun flushPendingNewSessionRequests() {
        while (true) {
            val current = synchronized(lock) {
                val handler = onOpenNewSessionRequest
                val pending = pendingNewSessionRequests.removeFirstOrNull()
                if (handler == null || pending == null) null else handler to pending
            } ?: break
            val (handler, pending) = current
            val upstream = runCatching {
                handler(pending.uri)
            }.getOrElse { error ->
                pending.result.completeExceptionally(error)
                continue
            }
            bridgeResult(upstream, pending.result)
        }
    }

    private fun currentCallbacks(): BrowserSessionStateCallbacks? {
        return synchronized(lock) {
            callbacks
        }
    }

    private fun <T> bridgeResult(
        source: GeckoResult<T>,
        target: GeckoResult<T>,
    ) {
        source.accept(
            { value ->
                target.complete(value)
            },
            { throwable ->
                target.completeExceptionally(
                    throwable ?: IllegalStateException("GeckoResult が null 例外で失敗しました"),
                )
            },
        )
    }

    private data class PendingNewSessionRequest(
        val uri: String,
        val result: GeckoResult<GeckoSession>,
    )

    private companion object {
        private const val BLANK_NAVIGATION_CLOSE_TIMEOUT_MS = 3000L
    }
}
