package net.matsudamper.browser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.net.URI
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.matsudamper.browser.data.ProfileId
import net.matsudamper.browser.data.ProfileRepository
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.TabRepository
import net.matsudamper.browser.data.WebAppData
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.data.WebAppRepository
import net.matsudamper.browser.data.extractSiteHost
import net.matsudamper.browser.data.resolvedBrowserSettings
import net.matsudamper.browser.data.resolvedHomepageUrl
import net.matsudamper.browser.feature.media.MediaWebExtension
import net.matsudamper.browser.feature.translatorapi.TranslatorApiWebExtension
import net.matsudamper.browser.feature.webapk.InstalledWebApk
import net.matsudamper.browser.feature.webapk.WebApkDisplayMode
import net.matsudamper.browser.feature.webapk.WebApkManager
import net.matsudamper.browser.translate.PageTranslationWebExtension
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession

internal data class WebAppUiState(
    val settings: BrowserSettingsUiState,
    /** ウェブアプリの唯一のタブ。起動先の解決とタブ作成が終わるまでは null */
    val tab: Tab?,
    val callbacks: Callbacks,
) {
    data class Tab(
        val tab: GeckoBrowserTabUiState,
        val startUrl: String,
        /** このホストの外へ遷移したらカスタムタブで開く。取り出せない起動 URL では null */
        val pinnedHost: String?,
        val launchInfo: WebAppLaunchInfo?,
        val registeredTitle: String?,
        val toolbarVisible: Boolean,
        val systemBarsVisible: Boolean,
    )

    @Stable
    interface Callbacks {
        /** 別画面へ渡したポップアップが生きている間、開いた元のタブを止めないよう保持し直す */
        fun onRetainOpenersOfLivePopups()

        fun findTabSecurityInfo(tabId: String): TabSecurityInfo?

        /** アプリの対応アドレスのリンクを開く。別のホストの URL は無視する */
        fun onOpenLink(url: String)

        /** window.open の要求をカスタムタブへ渡し、Gecko へ返すセッションを作成する */
        fun onOpenPopup(uri: String, openerTabId: String): GeckoSession
    }
}

internal class WebAppBrowserViewModel(
    private val launchRequest: WebAppLaunchRequest,
    tabRepository: TabRepository,
    private val webAppRepository: WebAppRepository,
    private val settingsRepository: SettingsRepository,
    private val profileRepository: ProfileRepository,
    private val webAppShortcutManager: WebAppShortcutManager,
    private val webApkManager: WebApkManager,
    private val webAuthnCompatStartup: WebAuthnCompatStartup,
    pageServices: BrowserTabPageServices,
    private val runtime: GeckoRuntime,
    private val mediaWebExtension: MediaWebExtension,
    private val pageTranslationWebExtension: PageTranslationWebExtension,
    private val translatorApiWebExtension: TranslatorApiWebExtension,
    applicationScope: CoroutineScope,
    private val backgroundSessionSuspender: BackgroundSessionSuspender,
) : ViewModel() {
    private val browserTabController = BrowserTabController(
        tabRepository = tabRepository,
        tabGroupRepository = null,
        profileRepository = null,
        isSinglePage = true,
        persistenceScope = applicationScope,
    )
    private val browserSessionLifecycleController = BrowserSessionLifecycleController(runtime)
    private val tabUiStateOwner = GeckoBrowserTabUiStateOwner(
        sessionLifecycleController = browserSessionLifecycleController,
        pageServices = pageServices,
    )

    private val webAppTabFlow = MutableStateFlow<WebAppTab?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val visibleTabFlow: Flow<VisibleTab?> = webAppTabFlow.flatMapLatest { tab ->
        if (tab == null) {
            flowOf(null)
        } else {
            combine(snapshotFlow { tab.browserTab.currentUrl }, observeToolbarSetting(tab)) { currentUrl, toolbarSetting ->
                VisibleTab(tab = tab, toolbarVisible = isToolbarVisible(url = currentUrl, toolbarSetting = toolbarSetting))
            }
        }
    }.distinctUntilChanged()

    val eventHandler = Channel<(Event) -> Unit>(Channel.UNLIMITED)

    private val windowOpenCustomTabLauncher = WindowOpenCustomTabLauncher(
        browserTabController = browserTabController,
        browserSessionLifecycleController = browserSessionLifecycleController,
        startCustomTab = { handoffToken ->
            eventHandler.trySend { it.startCustomTabForWindowOpen(handoffToken) }
        },
    )

    private val uiCallbacks = object : WebAppUiState.Callbacks {
        override fun onRetainOpenersOfLivePopups() {
            browserSessionLifecycleController.retainOpenersOfLivePopups(
                tabs = browserTabController.tabs,
                selectedTabId = browserTabController.selectedTabId,
            )
        }

        override fun findTabSecurityInfo(tabId: String): TabSecurityInfo? {
            return browserTabController.findTab(tabId)?.securityInfo
        }

        override fun onOpenLink(url: String) {
            viewModelScope.launch {
                val webAppTab = webAppTabFlow.filterNotNull().first()
                // exported な Activity は他アプリからも起動されるため、アプリと別のサイトは開かせない
                val linkUrl = ExternalInitialUrlPolicy.sanitize(url) ?: return@launch
                val linkHost = extractSiteHost(linkUrl) ?: return@launch
                if (!linkHost.equals(extractSiteHost(webAppTab.startUrl), ignoreCase = true)) return@launch
                webAppTab.browserTab.openExternalUrl(linkUrl)
            }
        }

        override fun onOpenPopup(uri: String, openerTabId: String): GeckoSession {
            return windowOpenCustomTabLauncher.open(uri = uri, openerTabId = openerTabId)
        }
    }

    val uiState: StateFlow<WebAppUiState?> = combine(
        settingsRepository.settings,
        visibleTabFlow,
    ) { settings, visibleTab ->
        WebAppUiState(
            settings = settings.resolvedBrowserSettings().toBrowserSettingsUiState(),
            tab = visibleTab?.let { (tab, toolbarVisible) ->
                WebAppUiState.Tab(
                    tab = tabUiStateOwner.resolve(tab.browserTab),
                    startUrl = tab.startUrl,
                    pinnedHost = runCatching { URI(tab.startUrl).host }.getOrNull(),
                    launchInfo = tab.launchInfo,
                    registeredTitle = tab.registeredTitle,
                    toolbarVisible = toolbarVisible,
                    systemBarsVisible = toolbarVisible || launchRequest.webApk?.display?.mode != WebApkDisplayMode.FULLSCREEN,
                )
            },
            callbacks = uiCallbacks,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )

    init {
        browserTabController.onTabListChanged = {
            browserSessionLifecycleController.retainOpenersOfLivePopups(
                tabs = browserTabController.tabs,
                selectedTabId = browserTabController.selectedTabId,
            )
        }
        // ページ翻訳と Translator API のブリッジは content script より先に MessageDelegate が要る。設定画面などで
        // タブの Composition が外れても外さないよう、セッションの寿命に合わせて張る。
        browserTabController.onTabSessionCreated = { session ->
            mediaWebExtension.registerSession(session)
            pageTranslationWebExtension.registerSession(session)
            translatorApiWebExtension.registerSession(session)
        }
        browserTabController.onTabSessionDisposed = { session ->
            mediaWebExtension.releaseSession(session)
            pageTranslationWebExtension.unregisterSession(session)
            translatorApiWebExtension.unregisterSession(session)
        }
        trackBackgroundSessions(
            suspender = backgroundSessionSuspender,
            browserTabController = browserTabController,
            lifecycleController = browserSessionLifecycleController,
        )
        viewModelScope.launch {
            settingsRepository.settings
                .map { it.enableThirdPartyCa }
                .distinctUntilChanged()
                .collect { enableThirdPartyCa ->
                    runtime.settings.setEnterpriseRootsEnabled(enableThirdPartyCa)
                }
        }
        // Activity再生成（フォルダブル開閉等）では ViewModel ごとタブが残るため、タブの作成はここで一度だけ行う。
        // タブの破棄は onCleared() で行う。
        viewModelScope.launch {
            webAuthnCompatStartup.awaitReady()
            val migratedLaunchInfo = migrateLegacyShortcut(launchRequest.target)
            if (migratedLaunchInfo == null) {
                webAppTabFlow.value = createWebAppTab(launchRequest)
            } else {
                eventHandler.trySend { it.relaunch(migratedLaunchInfo) }
            }
        }
    }

    private fun observeToolbarSetting(tab: WebAppTab): Flow<Boolean?> {
        val webAppId = tab.launchInfo?.webAppId
        return if (webAppId == null) {
            flowOf(null)
        } else {
            webAppRepository.observeWebApp(webAppId).map { it?.toolbarVisible }
        }
    }

    /**
     * アドレスバーを隠すアプリでも、どのサイトを見ているかわかるよう、サイトが指定した範囲の外では表示する
     * @param toolbarSetting 利用者が選んでいなければ null
     */
    private fun isToolbarVisible(url: String, toolbarSetting: Boolean?): Boolean {
        val display = launchRequest.webApk?.display
        val scope = launchRequest.webApk?.scope
        return when {
            display == null || scope == null -> true
            toolbarSetting ?: display.showsToolbarByDefault() -> true
            !isHttpUri(url) -> false
            else -> !WebAppManifestLinks(startUrl = scope, scope = scope).contains(url)
        }
    }

    override fun onCleared() {
        browserTabController.close()
    }

    /**
     * 起動先を解決してタブを作る。
     * 登録済みのウェブアプリはプロセス終了後に Activity が再生成されたとき復元できるよう、sessionState を保存し続ける。
     */
    private suspend fun createWebAppTab(launchRequest: WebAppLaunchRequest): WebAppTab {
        val destination = resolveLaunchDestination(launchRequest)
        val startUrl = destination.pageUrl ?: settingsRepository.settings.first().resolvedHomepageUrl()
        val tab = browserTabController.createAndAppendTab(
            initialUrl = startUrl,
            restoredSessionState = destination.restoredSessionState,
            profileId = resolveRegisteredProfileId(destination.profileId),
        )
        val webAppId = destination.webAppId
        if (webAppId != null) {
            viewModelScope.launch {
                snapshotFlow { tab.sessionState }.collect { sessionState ->
                    webAppRepository.saveSessionState(webAppId, sessionState)
                }
            }
        }
        viewModelScope.launch {
            snapshotFlow { tab.currentUrl }.collectLatest { currentUrl ->
                fetchHighQualityFavicon(tab, currentUrl)
            }
        }
        val registeredWebApp = webAppId?.let { id -> webAppRepository.getWebApp(id) }
        val launchInfo = registeredWebApp?.let { webApp ->
            WebAppLaunchInfo(
                webAppId = webApp.id,
                startUrl = startUrl,
                profileId = destination.profileId,
            )
        }
        return WebAppTab(
            browserTab = tab,
            startUrl = startUrl,
            launchInfo = launchInfo,
            registeredTitle = registeredWebApp?.title,
        )
    }

    /**
     * 起動するページとプロファイルを解決する。
     * ページ URL は http/https の場合のみ採用し、それ以外は null にしてホームページにフォールバックさせる。
     * 削除済みのウェブアプリもホームページにフォールバックさせる。
     * バックアップの復元などで登録だけ消えたアプリは、ホームのアイコンが残っていれば作り直す。
     */
    private suspend fun resolveLaunchDestination(launchRequest: WebAppLaunchRequest): LaunchDestination {
        return when (val target = launchRequest.target) {
            null -> LaunchDestination.homepage()

            is WebAppLaunchTarget.Legacy -> LaunchDestination(
                pageUrl = ExternalInitialUrlPolicy.sanitize(target.pageUrl),
                profileId = target.profileId,
                webAppId = null,
                restoredSessionState = null,
            )

            is WebAppLaunchTarget.Registered -> {
                val webApp = webAppRepository.getWebApp(target.webAppId) ?: restoreFromInstalledIcon(target)
                if (webApp == null) {
                    LaunchDestination.homepage()
                } else {
                    LaunchDestination(
                        pageUrl = ExternalInitialUrlPolicy.sanitize(webApp.startUrl),
                        profileId = webApp.profileId,
                        webAppId = webApp.id,
                        restoredSessionState = if (launchRequest.restoresSession) {
                            webAppRepository.loadSessionState(webApp.id)
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    /**
     * 登録の無い ID で起動されたとき、同じ起動 URI のアイコンがホームにあるか APK がインストールされていれば、
     * その情報から同じ ID で登録を作り直す。それ以外（他アプリからの Intent 等）から起動したときは作らない。
     */
    private suspend fun restoreFromInstalledIcon(target: WebAppLaunchTarget.Registered): WebAppData? {
        val pageUrl = ExternalInitialUrlPolicy.sanitize(target.pageUrl) ?: return null
        val title = withContext(Dispatchers.IO) {
            webAppShortcutManager.findPinnedShortcut(target.launchUri)?.label
                ?: webApkManager.findInstalled(target.webAppId)?.takeIf { it.launchUri == target.launchUri }?.label
        } ?: return null
        return webAppRepository.restoreWebApp(
            webAppId = target.webAppId,
            profileId = target.profileId,
            startUrl = pageUrl,
            title = title,
        )
    }

    /**
     * 旧形式のアイコンから起動したとき、DB に登録してアイコンを新形式へ書き換え、移行後の起動情報を返す。
     * ピン留めされたアイコン以外（他アプリからの Intent 等）から起動したときは登録しない。
     */
    private suspend fun migrateLegacyShortcut(target: WebAppLaunchTarget?): WebAppLaunchInfo? {
        if (target !is WebAppLaunchTarget.Legacy) return null
        val pageUrl = ExternalInitialUrlPolicy.sanitize(target.pageUrl) ?: return null
        val shortcut = withContext(Dispatchers.IO) {
            webAppShortcutManager.findPinnedShortcut(target.launchUri)
        } ?: return null
        val webAppId = webAppRepository.addWebApp(
            profileId = target.profileId,
            startUrl = pageUrl,
            title = shortcut.label,
        )
        val launchInfo = WebAppLaunchInfo(webAppId = webAppId, startUrl = pageUrl, profileId = target.profileId)
        // アイコンが旧形式のままだと次回の起動でまた別の登録を作ってしまうため、書き換えられなければ登録を取り消す
        val isMigrated = withContext(Dispatchers.IO) {
            webAppShortcutManager.migrateLegacyShortcut(shortcut, launchInfo)
        }
        if (!isMigrated) {
            webAppRepository.deleteWebApp(webAppId)
            return null
        }
        return launchInfo
    }

    /**
     * exported な Activity は他アプリから任意のプロファイル ID を渡され得るうえ、削除済みプロファイルのアプリも残るため、
     * 登録済みでないプロファイルはデフォルトプロファイルにフォールバックさせる。
     */
    private suspend fun resolveRegisteredProfileId(profileId: ProfileId): ProfileId {
        if (profileId == ProfileId.DEFAULT) return profileId
        val isRegistered = profileRepository.observeProfiles().first().any { it.id == profileId }
        return if (isRegistered) profileId else ProfileId.DEFAULT
    }

    /**
     * HomeScreenIconFetcher を用いてページの高品質アイコンを取得し、BrowserTab に保存する。
     * GeckoView が提供する 16x16 favicon や、<origin>/favicon.ico が 404 を返すサイトでも
     * apple-touch-icon や Web App Manifest 由来の大きなアイコンを取得できる。
     *
     * ただしセッションが既に favicon を持っている場合は上書きしない。
     * HomeScreenIconFetcher は Gecko セッション外の HttpURLConnection で取得するため、
     * 認証ページが未認証リクエストをログイン/ランディングページへリダイレクトすると
     * 無関係なアイコンを掴む恐れがある。あくまで favicon が無い場合のフォールバックに留める。
     */
    private suspend fun fetchHighQualityFavicon(browserTab: BrowserTab, pageUrl: String) {
        if (pageUrl.isBlank()) return
        if (browserTab.faviconBitmap != null) return
        val fetched = try {
            HomeScreenIconFetcher.fetchIcon(pageUrl = pageUrl, webAppManifestJson = null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return
        // fetch 中にセッション側が favicon を設定した場合も上書きしない
        if (browserTab.currentUrl == pageUrl && browserTab.faviconBitmap == null) {
            browserTab.faviconBitmap = fetched
        }
    }

    interface Event {
        /** [handoffToken] を載せて、window.open の子を表示するカスタムタブを起動する */
        fun startCustomTabForWindowOpen(handoffToken: String)

        /**
         * 旧形式から移行したので、新しい起動 URI のタスクで開き直す。
         * documentLaunchMode はタスクを起動 URI で照合するため、旧 URI のタスクのままだと
         * 書き換え後のアイコンから開いたときに同じアプリのタスクがもう一つできる。
         */
        fun relaunch(launchInfo: WebAppLaunchInfo)
    }

    private data class LaunchDestination(
        val pageUrl: String?,
        val profileId: ProfileId,
        val webAppId: WebAppId?,
        val restoredSessionState: String?,
    ) {
        companion object {
            fun homepage(): LaunchDestination = LaunchDestination(
                pageUrl = null,
                profileId = ProfileId.DEFAULT,
                webAppId = null,
                restoredSessionState = null,
            )
        }
    }
}

/**
 * @param restoresSession プロセス終了後に Recents から Activity が再生成されたときだけ true にし、前回のページ状態を復元する
 * @param webApk APK から起動した画面でなければ null
 */
internal data class WebAppLaunchRequest(
    val target: WebAppLaunchTarget?,
    val restoresSession: Boolean,
    val webApk: InstalledWebApk?,
)

private data class WebAppTab(
    val browserTab: BrowserTab,
    val startUrl: String,
    val launchInfo: WebAppLaunchInfo?,
    val registeredTitle: String?,
)

private data class VisibleTab(
    val tab: WebAppTab,
    val toolbarVisible: Boolean,
)
