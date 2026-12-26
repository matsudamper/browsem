package net.matsudamper.browser

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.SiteSettingsRepository
import net.matsudamper.browser.data.address.AddressRepository
import net.matsudamper.browser.data.crashlog.CrashLogRepository
import net.matsudamper.browser.data.forminput.FormInputRepository
import net.matsudamper.browser.feature.addressautofill.AddressAutofillCoordinator
import net.matsudamper.browser.feature.addressautofill.AddressAutofillDelegate
import net.matsudamper.browser.feature.devtools.DevToolsWebExtension
import net.matsudamper.browser.feature.findinpage.FindInPageWebExtension
import net.matsudamper.browser.feature.forminputautofill.FormInputAutofillCoordinator
import net.matsudamper.browser.feature.media.GeckoMediaSessionDelegate
import net.matsudamper.browser.feature.media.MediaWebExtension
import net.matsudamper.browser.feature.mocklocation.MockLocationWebExtension
import net.matsudamper.browser.feature.networklog.NetworkLogEntry
import net.matsudamper.browser.feature.networklog.NetworkLogStore
import net.matsudamper.browser.feature.networklog.NetworkLogWebExtension
import net.matsudamper.browser.feature.themecolor.ThemeColorWebExtension
import net.matsudamper.browser.feature.twittershare.TwitterShareWebExtension
import net.matsudamper.browser.feature.viewportscale.ViewportScaleWebExtension
import net.matsudamper.browser.feature.websharefiles.WebShareFilesWebExtension
import net.matsudamper.browser.translate.PageTranslationWebExtension
import net.matsudamper.browser.ui.browser.BrowserScreenUiState
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession

internal data class GeckoBrowserTabUiState(
    val browserTab: BrowserTab,
    val sessionCallbacks: SessionCallbacks,
    val pageCallbacks: PageCallbacks,
) {
    @Stable
    interface SessionCallbacks {
        /** 閉じているセッションを開き直し、ページの状態を復元する */
        fun onRestoreSession()

        fun onPauseSession()

        fun onNotifyExtensionsActiveTab()

        fun hasPendingInitialLoad(): Boolean

        fun onPerformInitialLoadIfPending()

        /** window.open の関係に参加しているセッションは閉じると開き直せないため false を返す */
        fun canRecreateSession(): Boolean
    }

    /** タブのページと、ページへ注入している拡張機能とのやり取り */
    @Stable
    interface PageCallbacks {
        val consoleEntries: Flow<List<DevToolsWebExtension.ConsoleEntry>>
        val networkLogEntries: StateFlow<List<NetworkLogEntry>>

        /** 通信ログ上でこのタブを表す ID。拡張機能がタブを特定できるまでは null */
        val networkLogTabId: Flow<Int?>

        fun createScreenState(
            homepageUrl: String,
            searchTemplate: String,
            isSinglePageMode: Boolean,
            webAppPinnedHost: String?,
            onWebAppCrossDomainNavigation: ((String) -> Unit)?,
            coroutineScope: CoroutineScope,
            context: Context,
            onHistoryRecord: (suspend (url: String, title: String, profileId: String) -> Long)?,
            onHistoryTitleUpdate: (suspend (id: Long, title: String) -> Unit)?,
            onRequestDownloadNotificationPermission: suspend () -> Unit,
            onRequestAndroidPermissions: suspend (Array<String>) -> Array<String>,
            externalDownloadDialogListener: BrowserScreenUiState.ExternalDownloadDialogListener?,
            externalTabInitialUrl: String?,
        ): BrowserTabScreenState

        /** ページからの通知を [listener] で受け取り始める。画面を外すときは [onUnbindPageEvents] を呼ぶ */
        fun onBindPageEvents(listener: PageEventListener)

        fun onUnbindPageEvents()

        /** バックグラウンド再生中などで、画面を外してもセッションの表示先を保持すべきか */
        fun shouldKeepSessionAttached(): Boolean

        fun createMediaSessionDelegate(): GeckoMediaSessionDelegate

        fun createAddressAutofillDelegate(): AddressAutofillDelegate

        fun onAttachAutofill(host: PromptDialogState)

        fun onDetachAutofill()

        fun onWindowFocusChanged(hasFocus: Boolean)

        fun onRequestSaveFocusedFormField()

        /** @return ランチャーがショートカットの追加に対応していなければ false */
        suspend fun onPinWebAppToHome(
            target: AddToHomeScreenTarget,
            label: String,
            favicon: Bitmap?,
            onRegisterWebApp: suspend (url: String, title: String, profileId: String) -> String,
        ): Boolean

        fun createDevToolsConsoleStateHolder(
            context: Context,
            onDismissRequest: () -> Unit,
        ): DevToolsConsoleStateHolder

        /** コンソール画面を開いている間だけ、ページ側の console 出力を転送させる */
        fun onSetConsoleWatching(watching: Boolean)

        fun createNetworkLogStateHolder(
            context: Context,
            coroutineScope: CoroutineScope,
            onDismiss: () -> Unit,
        ): NetworkLogStateHolder
    }

    interface PageEventListener {
        /** iframe からの位置情報要求をトップレベルサイトの設定で制御するために使う */
        fun currentPageUrl(): String?

        fun onThemeColorReported(color: Color?, reportedUrl: String)

        fun onVisualViewportScaleChanged(scale: Float)

        fun onRegexFindResult(current: Int, total: Int, error: String?)

        fun onTwitterShareRequested(data: TwitterShareWebExtension.TwitterShareData)

        fun onWebShareFilesRequested(
            request: WebShareFilesWebExtension.WebShareFilesRequest,
            geckoResult: GeckoResult<Any>,
        )

        fun onExtensionActionPopupChanged(popup: WebExtensionActionController.PopupRequest?)

        fun onDevToolsFocusedInputChanged(focusedInput: DevToolsWebExtension.FocusedInputInfo?)

        fun onBackgroundPlaybackStopped()
    }
}

/** タブの画面がページとやり取りするために使う、プロセスで共有の機能一式 */
internal class BrowserTabPageServices(
    val geckoDownloadManager: GeckoDownloadManager,
    val siteSettingsRepository: SiteSettingsRepository,
    val settingsRepository: SettingsRepository,
    val crashLogRepository: CrashLogRepository,
    val webAppShortcutManager: WebAppShortcutManager,
    val addressRepository: AddressRepository,
    val formInputRepository: FormInputRepository,
    val addressAutofillCoordinator: AddressAutofillCoordinator,
    val formInputAutofillCoordinator: FormInputAutofillCoordinator,
    val webExtensionActionController: WebExtensionActionController,
    val networkLogStore: NetworkLogStore,
    val themeColorWebExtension: ThemeColorWebExtension,
    val mediaWebExtension: MediaWebExtension,
    val mockLocationWebExtension: MockLocationWebExtension,
    val viewportScaleWebExtension: ViewportScaleWebExtension,
    val findInPageWebExtension: FindInPageWebExtension,
    val twitterShareWebExtension: TwitterShareWebExtension,
    val webShareFilesWebExtension: WebShareFilesWebExtension,
    val devToolsWebExtension: DevToolsWebExtension,
    val networkLogWebExtension: NetworkLogWebExtension,
    val pageTranslationWebExtension: PageTranslationWebExtension,
)

/**
 * タブごとの [GeckoBrowserTabUiState] を使い回す。
 * 同じタブに毎回別のインスタンスを返すと、画面側がタブを差し替えたと判断してセッションを張り直す。
 */
internal class GeckoBrowserTabUiStateOwner(
    private val sessionLifecycleController: BrowserSessionLifecycleController,
    private val pageServices: BrowserTabPageServices,
) {
    private var uiStates = mapOf<String, GeckoBrowserTabUiState>()

    fun resolve(tabs: List<BrowserTab>): Map<String, GeckoBrowserTabUiState> {
        val resolved = tabs.associate { tab ->
            tab.tabId to (uiStates[tab.tabId]?.takeIf { it.browserTab === tab } ?: create(tab))
        }
        uiStates = resolved
        return resolved
    }

    fun resolve(tab: BrowserTab): GeckoBrowserTabUiState {
        return resolve(listOf(tab)).getValue(tab.tabId)
    }

    private fun create(tab: BrowserTab): GeckoBrowserTabUiState {
        return GeckoBrowserTabUiState(
            browserTab = tab,
            sessionCallbacks = object : GeckoBrowserTabUiState.SessionCallbacks {
                override fun onRestoreSession() {
                    sessionLifecycleController.restoreSession(tab)
                }

                override fun onPauseSession() {
                    sessionLifecycleController.pauseSession(tab)
                }

                override fun onNotifyExtensionsActiveTab() {
                    sessionLifecycleController.notifyExtensionsActiveTab(tab.session)
                }

                override fun hasPendingInitialLoad(): Boolean {
                    return sessionLifecycleController.hasPendingInitialLoad(tab)
                }

                override fun onPerformInitialLoadIfPending() {
                    sessionLifecycleController.performInitialLoadIfPending(tab)
                }

                override fun canRecreateSession(): Boolean {
                    return sessionLifecycleController.canRecreateSession(tab)
                }
            },
            pageCallbacks = PageCallbacksImpl(tab = tab, services = pageServices),
        )
    }
}

private class PageCallbacksImpl(
    private val tab: BrowserTab,
    private val services: BrowserTabPageServices,
) : GeckoBrowserTabUiState.PageCallbacks {
    private val session: GeckoSession get() = tab.session
    private var backgroundPlaybackStoppedListener: ((GeckoSession) -> Unit)? = null

    override val consoleEntries: Flow<List<DevToolsWebExtension.ConsoleEntry>> =
        services.devToolsWebExtension.consoleEntries
            .map { entriesBySession -> entriesBySession[tab.session].orEmpty() }
            .distinctUntilChanged()

    override val networkLogEntries: StateFlow<List<NetworkLogEntry>> = services.networkLogStore.entries

    override val networkLogTabId: Flow<Int?> = services.networkLogWebExtension.sessionTabIds
        .map { tabIds -> tabIds[tab.session] }
        .distinctUntilChanged()

    override fun createScreenState(
        homepageUrl: String,
        searchTemplate: String,
        isSinglePageMode: Boolean,
        webAppPinnedHost: String?,
        onWebAppCrossDomainNavigation: ((String) -> Unit)?,
        coroutineScope: CoroutineScope,
        context: Context,
        onHistoryRecord: (suspend (url: String, title: String, profileId: String) -> Long)?,
        onHistoryTitleUpdate: (suspend (id: Long, title: String) -> Unit)?,
        onRequestDownloadNotificationPermission: suspend () -> Unit,
        onRequestAndroidPermissions: suspend (Array<String>) -> Array<String>,
        externalDownloadDialogListener: BrowserScreenUiState.ExternalDownloadDialogListener?,
        externalTabInitialUrl: String?,
    ): BrowserTabScreenState {
        return BrowserTabScreenState(
            browserTab = tab,
            homepageUrl = homepageUrl,
            searchTemplate = searchTemplate,
            isSinglePageMode = isSinglePageMode,
            webAppPinnedHost = webAppPinnedHost,
            onWebAppCrossDomainNavigation = onWebAppCrossDomainNavigation,
            coroutineScope = coroutineScope,
            geckoDownloadManager = services.geckoDownloadManager,
            findInPageWebExtension = services.findInPageWebExtension,
            devToolsWebExtension = services.devToolsWebExtension,
            siteSettingsRepository = services.siteSettingsRepository,
            settingsRepository = services.settingsRepository,
            webExtensionActionController = services.webExtensionActionController,
            pageTranslationWebExtension = services.pageTranslationWebExtension,
            crashLogRepository = services.crashLogRepository,
            webAppShortcutManager = services.webAppShortcutManager,
            context = context,
            onHistoryRecord = onHistoryRecord,
            onHistoryTitleUpdate = onHistoryTitleUpdate,
            onRequestDownloadNotificationPermission = onRequestDownloadNotificationPermission,
            onRequestAndroidPermissions = onRequestAndroidPermissions,
            externalDownloadDialogListener = externalDownloadDialogListener,
            externalTabInitialUrl = externalTabInitialUrl,
        )
    }

    override fun onBindPageEvents(listener: GeckoBrowserTabUiState.PageEventListener) {
        val playbackStoppedListener: (GeckoSession) -> Unit = { stoppedSession ->
            if (stoppedSession === session) {
                listener.onBackgroundPlaybackStopped()
            }
        }
        backgroundPlaybackStoppedListener = playbackStoppedListener
        services.mediaWebExtension.addBackgroundPlaybackStoppedListener(playbackStoppedListener)
        services.themeColorWebExtension.registerSession(session, listener::onThemeColorReported)
        services.mediaWebExtension.registerSession(session, tab.tabId)
        services.mockLocationWebExtension.registerSession(session, listener::currentPageUrl)
        services.viewportScaleWebExtension.registerSession(session, listener::onVisualViewportScaleChanged)
        services.findInPageWebExtension.registerSession(session, listener::onRegexFindResult)
        services.twitterShareWebExtension.registerSession(session, listener::onTwitterShareRequested)
        services.webShareFilesWebExtension.registerSession(session, listener::onWebShareFilesRequested)
        // これを設定しないと拡張機能がタブごとに出すアイコン・ポップアップを受け取れない
        services.webExtensionActionController.registerSession(session, listener::onExtensionActionPopupChanged)
        services.devToolsWebExtension.registerSession(session, listener::onDevToolsFocusedInputChanged)
        // 通信ログ自体はバックグラウンドスクリプトが常時収集しており、
        // ここではセッションと webRequest の tabId を対応付けるために登録する
        services.networkLogWebExtension.registerSession(session)
    }

    override fun onUnbindPageEvents() {
        val playbackStoppedListener = backgroundPlaybackStoppedListener
        if (playbackStoppedListener != null) {
            services.mediaWebExtension.removeBackgroundPlaybackStoppedListener(playbackStoppedListener)
            backgroundPlaybackStoppedListener = null
        }
        services.themeColorWebExtension.unregisterSession(session)
        services.mediaWebExtension.unregisterSession(session)
        services.mockLocationWebExtension.unregisterSession(session)
        services.viewportScaleWebExtension.unregisterSession(session)
        services.findInPageWebExtension.unregisterSession(session)
        services.twitterShareWebExtension.unregisterSession(session)
        services.webShareFilesWebExtension.unregisterSession(session)
        services.webExtensionActionController.unregisterSession(session)
        services.devToolsWebExtension.unregisterSession(session)
        services.networkLogWebExtension.unregisterSession(session)
    }

    override fun shouldKeepSessionAttached(): Boolean {
        return services.mediaWebExtension.shouldKeepSessionAttached(session)
    }

    override fun createMediaSessionDelegate(): GeckoMediaSessionDelegate {
        return GeckoMediaSessionDelegate(services.mediaWebExtension)
    }

    override fun createAddressAutofillDelegate(): AddressAutofillDelegate {
        return AddressAutofillDelegate(coordinator = services.addressAutofillCoordinator)
    }

    override fun onAttachAutofill(host: PromptDialogState) {
        services.addressAutofillCoordinator.attach(
            session = session,
            host = host,
            addressRepository = services.addressRepository,
        )
        services.formInputAutofillCoordinator.attach(
            session = session,
            host = host,
            formInputRepository = services.formInputRepository,
        )
    }

    override fun onDetachAutofill() {
        services.addressAutofillCoordinator.detach(session)
        services.formInputAutofillCoordinator.detach(session)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        services.addressAutofillCoordinator.onWindowFocusChanged(session, hasFocus)
    }

    override fun onRequestSaveFocusedFormField() {
        services.formInputAutofillCoordinator.requestSaveFocusedField(session)
    }

    override suspend fun onPinWebAppToHome(
        target: AddToHomeScreenTarget,
        label: String,
        favicon: Bitmap?,
        onRegisterWebApp: suspend (url: String, title: String, profileId: String) -> String,
    ): Boolean {
        return pinWebAppToHome(
            webAppShortcutManager = services.webAppShortcutManager,
            target = target,
            label = label,
            favicon = favicon,
            onRegisterWebApp = onRegisterWebApp,
        )
    }

    override fun createDevToolsConsoleStateHolder(
        context: Context,
        onDismissRequest: () -> Unit,
    ): DevToolsConsoleStateHolder {
        return DevToolsConsoleStateHolder(
            session = session,
            extension = services.devToolsWebExtension,
            context = context,
            onDismissRequest = onDismissRequest,
        )
    }

    override fun onSetConsoleWatching(watching: Boolean) {
        services.devToolsWebExtension.setConsoleWatching(session, watching)
    }

    override fun createNetworkLogStateHolder(
        context: Context,
        coroutineScope: CoroutineScope,
        onDismiss: () -> Unit,
    ): NetworkLogStateHolder {
        return NetworkLogStateHolder(
            extension = services.networkLogWebExtension,
            store = services.networkLogStore,
            context = context,
            coroutineScope = coroutineScope,
            onDismiss = onDismiss,
        )
    }
}
