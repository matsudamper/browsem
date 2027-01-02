package net.matsudamper.browser

import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import net.matsudamper.browser.bitwardenrequest.BitwardenRequestStore
import net.matsudamper.browser.camera.CameraControlState
import net.matsudamper.browser.camera.GeckoCameraController
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.SiteGeolocationState
import net.matsudamper.browser.data.SitePermissionState
import net.matsudamper.browser.data.SiteSettingsRepository
import net.matsudamper.browser.data.TranslationProvider
import net.matsudamper.browser.data.address.AddressRepository
import net.matsudamper.browser.data.crashlog.CrashLogRepository
import net.matsudamper.browser.data.download.DownloadRecord
import net.matsudamper.browser.data.forminput.FormInputRepository
import net.matsudamper.browser.feature.addressautofill.AddressAutofillCoordinator
import net.matsudamper.browser.feature.addressautofill.AddressAutofillDelegate
import net.matsudamper.browser.feature.bitwardenrequest.BitwardenRequestWebExtension
import net.matsudamper.browser.feature.devtools.DevToolsWebExtension
import net.matsudamper.browser.feature.findinpage.FindInPageWebExtension
import net.matsudamper.browser.feature.forminputautofill.FormInputAutofillCoordinator
import net.matsudamper.browser.feature.media.GeckoMediaSessionDelegate
import net.matsudamper.browser.feature.media.MediaWebExtension
import net.matsudamper.browser.feature.mocklocation.MockLocationWebExtension
import net.matsudamper.browser.feature.networklog.NetworkLogBody
import net.matsudamper.browser.feature.networklog.NetworkLogEntry
import net.matsudamper.browser.feature.networklog.NetworkLogStore
import net.matsudamper.browser.feature.networklog.NetworkLogWebExtension
import net.matsudamper.browser.feature.themecolor.ThemeColorWebExtension
import net.matsudamper.browser.feature.twittershare.TwitterShareWebExtension
import net.matsudamper.browser.feature.viewportscale.ViewportScaleWebExtension
import net.matsudamper.browser.feature.webapk.WebApkInstallResult
import net.matsudamper.browser.feature.webapk.WebApkManager
import net.matsudamper.browser.feature.websharefiles.WebShareFilesWebExtension
import net.matsudamper.browser.translate.PageTranslationCache
import net.matsudamper.browser.translate.PageTranslationWebExtension
import net.matsudamper.browser.translate.TranslationLanguages
import net.matsudamper.browser.translate.TranslationProgress
import net.matsudamper.browser.translate.Translator
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebResponse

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

        suspend fun onInstallWebApk(
            target: AddToHomeScreenTarget,
            label: String,
            favicon: Bitmap?,
            onRegisterWebApp: suspend (url: String, title: String, profileId: String) -> String,
        ): WebApkInstallResult

        /** コンソール画面を開いている間だけ、ページ側の console 出力を転送させる */
        fun onSetConsoleWatching(watching: Boolean)

        fun onExecuteConsoleScript(code: String, onFinished: () -> Unit)

        fun onClearConsoleEntries()

        /** ページでフォーカス中の入力欄を問い合わせる。結果は [PageEventListener.onDevToolsFocusedInputChanged] に届く */
        fun onRequestDevToolsFocusedInput()

        fun onClearNetworkLog(tabId: Int?)

        fun onRequestNetworkLogBody(
            requestId: String,
            url: String,
            method: String,
            onResult: (NetworkLogBody) -> Unit,
        )

        fun onFindInPageSearch(query: String, isRegex: Boolean)

        fun onFindInPageNext()

        fun onFindInPagePrevious()

        fun onFindInPageClear()

        suspend fun onScanSemanticPage(expectedUrl: String?): PageTranslationWebExtension.PageSnapshot

        fun onClearSemanticHighlights()

        suspend fun onTranslatePage(
            pageUrl: String,
            pageTranslationCache: PageTranslationCache,
            provider: TranslationProvider,
            fromLanguage: String?,
            toLanguage: String,
            geminiNanoModelKey: String,
            onTranslateStateChanged: (Translator.TranslateState) -> Unit,
            onTranslateProgressChanged: (TranslationProgress) -> Unit,
        ): TranslationLanguages?

        fun onStopTranslation(restoreOriginal: Boolean)

        /** 要求があったことを記録し、「サイトの設定」画面にカメラの項目を表示できるようにする */
        suspend fun onCameraPermissionRequested(host: String)

        suspend fun findCameraPermission(host: String): SitePermissionState

        suspend fun onSaveCameraPermission(host: String, state: SitePermissionState)

        /** 要求があったことを記録し、「サイトの設定」画面にマイクの項目を表示できるようにする */
        suspend fun onMicrophonePermissionRequested(host: String)

        suspend fun findMicrophonePermission(host: String): SitePermissionState

        suspend fun onSaveMicrophonePermission(host: String, state: SitePermissionState)

        /** 要求があったことを記録し、「サイトの設定」画面に自動再生の項目を表示できるようにする */
        suspend fun onAutoplayPermissionRequested(host: String)

        suspend fun findAutoplayPermission(host: String): SitePermissionState

        suspend fun onSaveAutoplayPermission(host: String, state: SitePermissionState)

        suspend fun findGeolocationState(host: String): SiteGeolocationState

        val cameraControlState: StateFlow<CameraControlState?>

        fun onSelectCameraMagnification(magnification: Float)

        fun onSwitchCameraFacing()

        suspend fun findDuplicateDownloads(url: String): List<DownloadRecord>

        fun onEnqueueDownload(url: String, referrerUrl: String, coroutineScope: CoroutineScope)

        suspend fun onEnqueueDownloadFromResponse(response: WebResponse, referrerUrl: String)

        /** ユーザーが決めた拡張機能アクションの並び順 */
        val extensionActionOrder: Flow<List<String>>

        /** このタブに対して有効な拡張機能アクション */
        fun extensionActions(
            actionClickHandler: WebExtensionActionController.ActionClickHandler,
        ): List<WebExtensionActionController.ActionUiState>

        fun onClickExtensionAction(extensionId: String)

        /** 拡張機能ポップアップの表示に使っていたセッションを破棄する */
        fun onCloseExtensionActionPopup()

        suspend fun onSaveExtensionActionOrder(extensionIds: List<String>)

        /** @return ランチャーがショートカットの追加に対応していなければ false */
        suspend fun onRequestPinRegisteredWebAppToHome(
            target: AddToHomeScreenTarget.RegisteredWebApp,
            fallbackFavicon: Bitmap?,
        ): Boolean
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

        /** @param requestId ログイン情報を受け取る画面へ渡す、要求の識別子 */
        fun onBitwardenCredentialRequested(requestId: String)

        fun onDevToolsFocusedInputChanged(focusedInput: DevToolsWebExtension.FocusedInputInfo?)

        fun onBackgroundPlaybackStopped()
    }
}

/** タブの画面がページとやり取りするために使う、プロセスで共有の機能一式 */
internal class BrowserTabPageServices(
    val geckoDownloadManager: GeckoDownloadManager,
    val siteSettingsRepository: SiteSettingsRepository,
    val geckoCameraController: GeckoCameraController,
    val settingsRepository: SettingsRepository,
    val crashLogRepository: CrashLogRepository,
    val webAppShortcutManager: WebAppShortcutManager,
    val webApkManager: WebApkManager,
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
    val bitwardenRequestWebExtension: BitwardenRequestWebExtension,
    val bitwardenRequestStore: BitwardenRequestStore,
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
        services.bitwardenRequestWebExtension.registerSession(session) { request ->
            listener.onBitwardenCredentialRequested(services.bitwardenRequestStore.put(request))
        }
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
        services.bitwardenRequestWebExtension.unregisterSession(session)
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

    override suspend fun onInstallWebApk(
        target: AddToHomeScreenTarget,
        label: String,
        favicon: Bitmap?,
        onRegisterWebApp: suspend (url: String, title: String, profileId: String) -> String,
    ): WebApkInstallResult {
        val resolvedLabel = label.ifBlank { target.url }
        return installWebApk(
            webApkManager = services.webApkManager,
            launchInfo = resolveLaunchInfo(
                target = target,
                title = resolvedLabel,
                onRegisterWebApp = onRegisterWebApp,
            ),
            label = resolvedLabel,
            favicon = favicon,
        )
    }

    override fun onSetConsoleWatching(watching: Boolean) {
        services.devToolsWebExtension.setConsoleWatching(session, watching)
    }

    override fun onExecuteConsoleScript(code: String, onFinished: () -> Unit) {
        services.devToolsWebExtension.executeScript(session, code, onFinished)
    }

    override fun onClearConsoleEntries() {
        services.devToolsWebExtension.clearConsoleEntries(session)
    }

    override fun onRequestDevToolsFocusedInput() {
        services.devToolsWebExtension.requestFocusedInput(session)
    }

    override fun onClearNetworkLog(tabId: Int?) {
        services.networkLogStore.clear(tabId)
    }

    override fun onRequestNetworkLogBody(
        requestId: String,
        url: String,
        method: String,
        onResult: (NetworkLogBody) -> Unit,
    ) {
        services.networkLogWebExtension.requestBody(
            requestId = requestId,
            url = url,
            method = method,
            onResult = onResult,
        )
    }

    override fun onFindInPageSearch(query: String, isRegex: Boolean) {
        services.findInPageWebExtension.search(session = session, query = query, isRegex = isRegex)
    }

    override fun onFindInPageNext() {
        services.findInPageWebExtension.findNext(session)
    }

    override fun onFindInPagePrevious() {
        services.findInPageWebExtension.findPrevious(session)
    }

    override fun onFindInPageClear() {
        services.findInPageWebExtension.clear(session)
    }

    override suspend fun onScanSemanticPage(expectedUrl: String?): PageTranslationWebExtension.PageSnapshot {
        return services.pageTranslationWebExtension.scanSemanticPage(
            session = session,
            expectedUrl = expectedUrl,
        )
    }

    override fun onClearSemanticHighlights() {
        services.pageTranslationWebExtension.clearSemanticHighlights(session)
    }

    override suspend fun onTranslatePage(
        pageUrl: String,
        pageTranslationCache: PageTranslationCache,
        provider: TranslationProvider,
        fromLanguage: String?,
        toLanguage: String,
        geminiNanoModelKey: String,
        onTranslateStateChanged: (Translator.TranslateState) -> Unit,
        onTranslateProgressChanged: (TranslationProgress) -> Unit,
    ): TranslationLanguages? {
        return PageTranslator(
            session = session,
            currentPageUrl = pageUrl,
            pageTranslationWebExtension = services.pageTranslationWebExtension,
            pageTranslationCache = pageTranslationCache,
            crashLogRepository = services.crashLogRepository,
        ).translatePage(
            provider = provider,
            fromLanguage = fromLanguage,
            toLanguage = toLanguage,
            geminiNanoModelKey = geminiNanoModelKey,
            onTranslateStateChanged = onTranslateStateChanged,
            onTranslateProgressChanged = onTranslateProgressChanged,
        )
    }

    override fun onStopTranslation(restoreOriginal: Boolean) {
        services.pageTranslationWebExtension.stopTranslation(session, restoreOriginal = restoreOriginal)
    }

    override suspend fun onCameraPermissionRequested(host: String) {
        services.siteSettingsRepository.markCameraPermissionRequested(host)
    }

    override suspend fun findCameraPermission(host: String): SitePermissionState {
        return services.siteSettingsRepository.getCameraPermission(host)
    }

    override suspend fun onSaveCameraPermission(host: String, state: SitePermissionState) {
        services.siteSettingsRepository.setCameraPermission(host = host, state = state)
    }

    override suspend fun onMicrophonePermissionRequested(host: String) {
        services.siteSettingsRepository.markMicrophonePermissionRequested(host)
    }

    override suspend fun findMicrophonePermission(host: String): SitePermissionState {
        return services.siteSettingsRepository.getMicrophonePermission(host)
    }

    override suspend fun onSaveMicrophonePermission(host: String, state: SitePermissionState) {
        services.siteSettingsRepository.setMicrophonePermission(host = host, state = state)
    }

    override suspend fun onAutoplayPermissionRequested(host: String) {
        services.siteSettingsRepository.markAutoplayPermissionRequested(host)
    }

    override suspend fun findAutoplayPermission(host: String): SitePermissionState {
        return services.siteSettingsRepository.getAutoplayPermission(host)
    }

    override suspend fun onSaveAutoplayPermission(host: String, state: SitePermissionState) {
        services.siteSettingsRepository.setAutoplayPermission(host = host, state = state)
    }

    override suspend fun findGeolocationState(host: String): SiteGeolocationState {
        return services.siteSettingsRepository.getGeolocationState(host)
    }

    override val cameraControlState: StateFlow<CameraControlState?> = services.geckoCameraController.state

    override fun onSelectCameraMagnification(magnification: Float) {
        services.geckoCameraController.selectMagnification(magnification)
    }

    override fun onSwitchCameraFacing() {
        services.geckoCameraController.switchFacing()
    }

    override suspend fun findDuplicateDownloads(url: String): List<DownloadRecord> {
        return services.geckoDownloadManager.findDuplicateDownloads(url)
    }

    override fun onEnqueueDownload(url: String, referrerUrl: String, coroutineScope: CoroutineScope) {
        services.geckoDownloadManager.enqueueDownload(
            url = url,
            referrerUrl = referrerUrl,
            coroutineScope = coroutineScope,
        )
    }

    override suspend fun onEnqueueDownloadFromResponse(response: WebResponse, referrerUrl: String) {
        services.geckoDownloadManager.enqueueDownloadFromResponse(response, referrerUrl)
    }

    override val extensionActionOrder: Flow<List<String>> = services.settingsRepository.settings
        .map { settings -> settings.extensionActionOrderList.toList() }
        .distinctUntilChanged()

    override fun extensionActions(
        actionClickHandler: WebExtensionActionController.ActionClickHandler,
    ): List<WebExtensionActionController.ActionUiState> {
        return services.webExtensionActionController.actions(session, actionClickHandler)
    }

    override fun onClickExtensionAction(extensionId: String) {
        services.webExtensionActionController.click(session, extensionId)
    }

    override fun onCloseExtensionActionPopup() {
        services.webExtensionActionController.closePopup(session)
    }

    override suspend fun onSaveExtensionActionOrder(extensionIds: List<String>) {
        services.settingsRepository.setExtensionActionOrder(extensionIds)
    }

    override suspend fun onRequestPinRegisteredWebAppToHome(
        target: AddToHomeScreenTarget.RegisteredWebApp,
        fallbackFavicon: Bitmap?,
    ): Boolean {
        return requestPinRegisteredWebAppToHome(
            webAppShortcutManager = services.webAppShortcutManager,
            target = target,
            fallbackFavicon = fallbackFavicon,
        )
    }
}
