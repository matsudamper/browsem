package net.matsudamper.browser

import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.matsudamper.browser.core.ExternalDownloadTabNavigationPolicy
import net.matsudamper.browser.data.ProfileData
import net.matsudamper.browser.data.ProfileIcon
import net.matsudamper.browser.data.ProfileId
import net.matsudamper.browser.data.ProfileRepository
import net.matsudamper.browser.data.ResolvedBrowserSettings
import net.matsudamper.browser.data.SemanticSearchProvider
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.SiteGeolocationState
import net.matsudamper.browser.data.SiteSettingsRepository
import net.matsudamper.browser.data.TabGroupId
import net.matsudamper.browser.data.TabGroupRepository
import net.matsudamper.browser.data.TabRepository
import net.matsudamper.browser.data.ThemeMode
import net.matsudamper.browser.data.TranslationProvider
import net.matsudamper.browser.data.resolvedBrowserSettings
import net.matsudamper.browser.data.resolvedInputAutoZoomEnabled
import net.matsudamper.browser.feature.media.MediaWebExtension
import net.matsudamper.browser.feature.mocklocation.MockLocationWebExtension
import net.matsudamper.browser.feature.translatorapi.TranslatorApiWebExtension
import net.matsudamper.browser.translate.PageTranslationWebExtension
import net.matsudamper.browser.ui.tabs.ProfileSwitcherUiState
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession

internal data class BrowserAppUiState(
    val themeMode: ThemeMode,
    val homepageUrl: String,
    val searchTemplate: String,
    val translationProvider: TranslationProvider,
    val geminiNanoModelKey: String,
    val geminiNanoSemanticSearchModelKey: String,
    val semanticSearchProvider: SemanticSearchProvider,
    val googleAiStudioApiKey: String,
    /** タブメニューのプロファイル切り替えアイコンから開く、プロファイル管理ダイアログの状態 */
    val profileSwitcher: ProfileSwitcherUiState,
    /** タブ一覧から開くプロファイル管理ダイアログの状態。選択・削除しても一覧を閉じない */
    val tabsProfileSwitcher: ProfileSwitcherUiState,
    /** タブ ID をキーにした、開いているタブの表示状態 */
    val tabs: Map<String, GeckoBrowserTabUiState>,
    val extensionInstall: ExtensionInstallUiState,
    val callbacks: Callbacks,
) {
    /** 拡張機能のインストールに伴う確認ダイアログ。表示しないものは null */
    data class ExtensionInstallUiState(
        val installPrompt: InstallPromptState?,
        val permissionPrompt: PermissionPromptState?,
        val failureMessage: String?,
    )

    @Stable
    interface Callbacks {
        /**
         * タブが開いているかを今の時点で問い合わせる。
         * [tabs] は反映が遅れるため、作成直後のタブの有無を判定するときはこちらを使う。
         */
        fun isTabOpen(tabId: String): Boolean

        /**
         * 選択中のタブを今の時点で問い合わせる。タブの復元が終わるまでは null を返す。
         * 画面へ戻った直後に選択を合わせ直すとき、反映の遅れた値で直前の選択を巻き戻さないために使う。
         */
        fun findRestoredSelectedTabId(): String?

        fun onInstallExtensionFromPage(pageUrl: String)

        fun onResolveExtensionInstallPrompt(allow: Boolean)

        fun onResolveExtensionPermissionPrompt(allow: Boolean)

        fun onDismissExtensionInstallFailure()

        /** 画面が前面へ戻ったら呼ぶ */
        fun onScreenResumed()

        /** Gecko が別画面の起動を必要としたときの依頼先を登録する。画面を破棄するときは [onDetachActivityDelegate] を呼ぶ */
        fun onAttachActivityDelegate(delegate: GeckoRuntime.ActivityDelegate)

        fun onDetachActivityDelegate(delegate: GeckoRuntime.ActivityDelegate)

        /**
         * 画面が終了するときに呼び、表示中の外部タブを片付ける。
         * 画面より長く生きるスコープで行うため、完了を待たない。
         */
        fun onScreenFinishing()

        /**
         * 外部 Intent の要求からタブを作成し、そのタブ ID を返す。
         * 開く前の選択タブを記録するため、返ったタブを選択する前に呼ぶ
         */
        suspend fun onOpenExternalTab(request: NewTabRequest): String

        /** 履歴やダウンロードの URL を開くタブを作成し、そのタブ ID を返す */
        suspend fun onOpenUrlInNewTab(url: String): String

        /** 開いた元のタブと同じグループにタブを作成し、そのタブ ID を返す */
        suspend fun onOpenTabFromOpener(url: String, referrerUrl: String?, openerTabId: String): String

        /** window.open などで Gecko から要求された新規セッションのタブを作成する */
        fun onCreateTabForNewSession(url: String, openerTabId: String): BrowserTab
        fun onExternalDownloadDialogResolved(tabId: String)
        fun onMoveTabToProfile(tabId: String, url: String, profileId: ProfileId)
        fun onSelectTab(tabId: String)

        /** 表示しようとしたタブが [tabs] に無いときに呼ぶ。閉じたタブでなければ復元完了を待って作成する */
        suspend fun onTabMissing(tabId: String)

        /** タブを閉じ、次に表示するタブ ID を返す。表示できるタブが残らない場合は null */
        fun onCloseTab(tabId: String): String?

        /** タブを閉じ、開いた元のタブが残っていればその ID を、無ければ次に表示するタブ ID を返す */
        fun onCloseTabAndBackToOpener(tabId: String): String?

        /** 別画面へ渡したポップアップが生きている間、開いた元のタブを止めないよう保持し直す */
        fun onRetainOpenersOfLivePopups()

        fun findTabSecurityInfo(tabId: String): TabSecurityInfo?

        /** Activity が閉じる直前に、表示中の外部タブを次回起動で復元されないよう片付ける */
        suspend fun onCleanupSelectedExternalTabOnActivityFinish()

        /** ホームページを開くタブを作成し、そのタブ ID を返す。[groupId] が null のときはグループを指定しない */
        suspend fun onCreateHomepageTab(
            insertAfterSelectedTab: Boolean,
            profileId: ProfileId?,
            groupId: TabGroupId?,
        ): String
    }
}

private data class BrowserLogicSettings(
    val themeMode: ThemeMode,
    val homepageUrl: String,
    val searchTemplate: String,
    val translationProvider: TranslationProvider,
    val geminiNanoModelKey: String,
    val geminiNanoSemanticSearchModelKey: String,
    val semanticSearchProvider: SemanticSearchProvider,
    val googleAiStudioApiKey: String,
    val enableThirdPartyCa: Boolean,
)

private data class ViewModelState(
    val logicSettings: BrowserLogicSettings? = null,
    val profiles: List<ProfileData> = listOf(),
    val profileTabCounts: Map<ProfileId, Int> = mapOf(),
    val browserTabs: List<BrowserTab> = listOf(),
    val extensionInstall: BrowserAppUiState.ExtensionInstallUiState = BrowserAppUiState.ExtensionInstallUiState(
        installPrompt = null,
        permissionPrompt = null,
        failureMessage = null,
    ),
)

internal data class ExternalTabFinishCleanup(
    val tabId: String,
    val nextSelectedTabId: String?,
)

@Stable
internal class BrowserViewModel(
    private val runtime: GeckoRuntime,
    private val mediaWebExtension: MediaWebExtension,
    pageServices: BrowserTabPageServices,
    private val settingsRepository: SettingsRepository,
    private val tabRepository: TabRepository,
    private val tabGroupRepository: TabGroupRepository,
    private val profileRepository: ProfileRepository,
    private val mockLocationWebExtension: MockLocationWebExtension,
    private val pageTranslationWebExtension: PageTranslationWebExtension,
    private val translatorApiWebExtension: TranslatorApiWebExtension,
    private val siteSettingsRepository: SiteSettingsRepository,
    private val applicationScope: CoroutineScope,
    private val backgroundSessionSuspender: BackgroundSessionSuspender,
    private val customTabProfileDeletionNotifier: CustomTabProfileDeletionNotifier,
    private val mainBrowserSessionHolder: MainBrowserSessionHolder,
    extensionRuntimeCoordinator: ExtensionRuntimeCoordinator,
    webExtensionActionController: WebExtensionActionController,
) : ViewModel() {
    private val browserTabController = BrowserTabController(
        tabRepository = tabRepository,
        tabGroupRepository = tabGroupRepository,
        profileRepository = profileRepository,
        isSinglePage = false,
        persistenceScope = applicationScope,
    )
    private val browserSessionLifecycleController = BrowserSessionLifecycleController(runtime)
    private val tabUiStateOwner = GeckoBrowserTabUiStateOwner(
        sessionLifecycleController = browserSessionLifecycleController,
        pageServices = pageServices,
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
    }

    // タブ復元完了シグナル。BrowserTabController が内部で管理し、構成変更後も有効。
    private val setupComplete: Deferred<Unit> get() = browserTabController.restoreComplete

    val eventHandler = Channel<(Event) -> Unit>(Channel.UNLIMITED)

    interface Event {
        fun onTabsRestored(tabId: String)

        /** 外部ダウンロードタブを閉じた後に遷移すべきタブ ID */
        fun onExternalDownloadTabClosed(targetTabId: String?)

        /** プロファイルの切り替え・タブ移動で、背後の Browser の選択タブを差し替える */
        fun selectTab(tabId: String)

        /**
         * タブ一覧を残したまま、背後の Browser の選択タブだけを差し替える。
         * [selectTab] は Tabs destination を外すため、一覧上のプロファイル操作では使わない。
         */
        fun replaceSelectedBrowserTab(tabId: String)
    }

    private val viewModelStateFlow = MutableStateFlow(ViewModelState())

    // uiState の初期化で即時に参照されるため、uiState より前に定義する
    private val profileCallbacks = object : ProfileSwitcherUiState.Callbacks {
        override fun onAddProfile() {
            addProfile()
        }
    }

    private val uiCallbacks = object : BrowserAppUiState.Callbacks {
        override suspend fun onOpenExternalTab(request: NewTabRequest): String {
            return openExternalTab(request)
        }

        override suspend fun onOpenUrlInNewTab(url: String): String {
            return openUrlInNewTab(url)
        }

        override suspend fun onOpenTabFromOpener(url: String, referrerUrl: String?, openerTabId: String): String {
            return openTabFromOpener(url = url, referrerUrl = referrerUrl, openerTabId = openerTabId)
        }

        override fun onCreateTabForNewSession(url: String, openerTabId: String): BrowserTab {
            return createTabForNewSession(url = url, openerTabId = openerTabId)
        }

        override fun onExternalDownloadDialogResolved(tabId: String) {
            resolveExternalDownloadDialog(tabId)
        }

        override fun onMoveTabToProfile(tabId: String, url: String, profileId: ProfileId) {
            moveTabToProfile(tabId, url, profileId)
        }

        override fun onSelectTab(tabId: String) {
            browserTabController.selectTab(tabId)
        }

        override suspend fun onTabMissing(tabId: String) {
            createMissingTabIfNotClosed(tabId)
        }

        override fun onCloseTab(tabId: String): String? {
            return browserTabController.closeTab(tabId)
        }

        override fun onCloseTabAndBackToOpener(tabId: String): String? {
            val openerTabId = browserTabController.findTab(tabId)?.openerTabId
            val fallbackTabId = browserTabController.closeTab(tabId)
            return openerTabId
                ?.takeIf { browserTabController.findTab(it) != null }
                ?: fallbackTabId
        }

        override fun onRetainOpenersOfLivePopups() {
            browserSessionLifecycleController.retainOpenersOfLivePopups(
                tabs = browserTabController.tabs,
                selectedTabId = browserTabController.selectedTabId,
            )
        }

        override fun findTabSecurityInfo(tabId: String): TabSecurityInfo? {
            return browserTabController.findTab(tabId)?.securityInfo
        }

        override fun isTabOpen(tabId: String): Boolean {
            return browserTabController.findTab(tabId) != null
        }

        override fun findRestoredSelectedTabId(): String? {
            if (!setupComplete.isCompleted) return null
            return browserTabController.selectedTabId
        }

        override fun onInstallExtensionFromPage(pageUrl: String) {
            extensionRuntime.installer.installFromCurrentPage(pageUrl)
        }

        override fun onResolveExtensionInstallPrompt(allow: Boolean) {
            extensionRuntime.installer.resolveInstallPrompt(allow)
        }

        override fun onResolveExtensionPermissionPrompt(allow: Boolean) {
            extensionRuntime.installer.resolvePermissionPrompt(allow)
        }

        override fun onDismissExtensionInstallFailure() {
            extensionRuntime.installer.dismissInstallFailure()
        }

        override fun onScreenResumed() {
            extensionRuntime.warmUp()
        }

        override fun onAttachActivityDelegate(delegate: GeckoRuntime.ActivityDelegate) {
            runtime.setActivityDelegate(delegate)
        }

        override fun onDetachActivityDelegate(delegate: GeckoRuntime.ActivityDelegate) {
            if (runtime.getActivityDelegate() === delegate) {
                runtime.setActivityDelegate(null)
            }
        }

        override fun onScreenFinishing() {
            applicationScope.launch {
                runCatching {
                    cleanupSelectedExternalTabOnActivityFinishIfNeeded()
                }.onFailure { error ->
                    Log.e("BrowserViewModel", "外部タブの終了クリーンアップに失敗", error)
                }
            }
        }

        override suspend fun onCleanupSelectedExternalTabOnActivityFinish() {
            cleanupSelectedExternalTabOnActivityFinishIfNeeded()
        }

        override suspend fun onCreateHomepageTab(
            insertAfterSelectedTab: Boolean,
            profileId: ProfileId?,
            groupId: TabGroupId?,
        ): String {
            val tabId = UUID.randomUUID().toString()
            if (groupId != null) {
                tabGroupRepository.assignTabToGroup(tabId, groupId)
            }
            return createTabWithHomepage(
                tabId = tabId,
                insertAfterSelectedTab = insertAfterSelectedTab,
                profileId = profileId,
            ).tabId
        }
    }

    private val extensionRuntime = MainBrowserExtensionRuntime(
        runtime = runtime,
        settingsRepository = settingsRepository,
        extensionRuntimeCoordinator = extensionRuntimeCoordinator,
        webExtensionActionController = webExtensionActionController,
        scope = viewModelScope,
        onCreateTab = { url, active -> createExtensionRequestedTab(url = url, active = active) },
    )

    val uiState: StateFlow<BrowserAppUiState?> = MutableStateFlow<BrowserAppUiState?>(null)
        .also { uiStateFlow ->
            viewModelScope.launch {
                viewModelStateFlow.collectLatest { state ->
                    uiStateFlow.update { state.toBrowserAppUiState() }
                }
            }
        }.asStateFlow()

    init {
        extensionRuntime.start()
        viewModelScope.launch {
            snapshotFlow {
                BrowserAppUiState.ExtensionInstallUiState(
                    installPrompt = extensionRuntime.installer.installPromptState,
                    permissionPrompt = extensionRuntime.installer.permissionPromptState,
                    failureMessage = extensionRuntime.installer.installFailureMessage,
                )
            }.collect { extensionInstall ->
                viewModelStateFlow.update { it.copy(extensionInstall = extensionInstall) }
            }
        }
        viewModelScope.launch {
            combine(
                profileRepository.observeProfiles(),
                profileRepository.observeTabCounts(),
            ) { profiles, tabCounts -> profiles to tabCounts }
                .collect { (profiles, tabCounts) ->
                    viewModelStateFlow.update { it.copy(profiles = profiles, profileTabCounts = tabCounts) }
                }
        }
        viewModelScope.launch {
            settingsRepository.settings.collectLatest { settings ->
                viewModelStateFlow.update {
                    it.copy(logicSettings = settings.resolvedBrowserSettings().toLogicSettings())
                }
            }
        }
        viewModelScope.launch {
            browserTabController.tabStoreState.collect {
                viewModelStateFlow.update { it.copy(browserTabs = browserTabController.tabs.toList()) }
            }
        }
        viewModelScope.launch {
            viewModelStateFlow
                .map { state -> state.logicSettings?.enableThirdPartyCa }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { enableThirdPartyCa ->
                    runtime.settings.setEnterpriseRootsEnabled(enableThirdPartyCa)
                }
        }
        viewModelScope.launch {
            settingsRepository.settings
                .map { settings -> settings.resolvedInputAutoZoomEnabled() }
                .distinctUntilChanged()
                .collect { inputAutoZoomEnabled ->
                    runtime.settings.setInputAutoZoomEnabled(inputAutoZoomEnabled)
                }
        }
        // アプリ起動時に位置情報設定（モック座標・サイトごとの扱い）を拡張機能へ反映する。
        // 設定画面を開かなくても前回セッションの設定が即座に有効になる。
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                siteSettingsRepository.geolocationStates(),
            ) { settings, geolocationStates -> settings to geolocationStates }
                .collectLatest { (settings, geolocationStates) ->
                    val lat = settings.mockLocationLatitude
                    val lng = settings.mockLocationLongitude
                    val resolvedLat = if (lat == 0.0 && lng == 0.0) MockLocationWebExtension.DEFAULT_LATITUDE else lat
                    val resolvedLng = if (lat == 0.0 && lng == 0.0) MockLocationWebExtension.DEFAULT_LONGITUDE else lng
                    mockLocationWebExtension.updateConfig(
                        MockLocationWebExtension.GeolocationConfig(
                            latitude = resolvedLat,
                            longitude = resolvedLng,
                            siteModes = geolocationStates.mapValues { (_, state) -> state.toGeolocationMode() },
                        ),
                    )
                }
        }
        // ページが位置情報を要求したら記録し、「サイトの設定」画面に位置情報の項目を表示できるようにする
        viewModelScope.launch {
            mockLocationWebExtension.geolocationRequestedHosts.collect { host ->
                // 記録に失敗しても収集そのものは止めない。viewModelScope の SupervisorJob 直下で
                // 要求ごとに処理し、一件の失敗で以降の要求を取りこぼさないようにする。
                viewModelScope.launch {
                    siteSettingsRepository.markGeolocationRequested(host)
                }
            }
        }
        // ViewModel 生成時にタブ復元を開始する。
        // バックスタックの状態に依存せず、復元は必ず実行される。
        viewModelScope.launch {
            // プロファイル導入前や削除済みプロファイルを指すタブをデフォルトへ寄せてから復元する。
            // 復元後に直しても、生成済み GeckoSession の contextId は変わらない
            profileRepository.createDefaultProfileIfEmpty()
            val tabId = restoreTabs()
            // 初回起動時にタブ件数表示が空になるのを防ぐため、タブ一覧画面を開く前に
            // デフォルトグループを作成し、復元済みタブを割り当てておく。
            // TabsScreenViewModel でも同様の初期化を行うが、最初に表示されるのは
            // BrowserScreen であり、グループ割当が無いと groupTabCount が null になる。
            tabGroupRepository.createDefaultGroupIfEmpty(
                browserTabController.tabs.map { it.tabId },
            )
            eventHandler.trySend { it.onTabsRestored(tabId) }
            assignUnassignedTabsToProfileGroup()
        }
    }

    /**
     * 閉じたタブの代替や未割当の opener から開いたタブなど、グループを決めずに作られるタブがある。
     * 未割当のままだとタブ一覧を開くまでタブ件数が表示されないため、プロファイルのグループへ入れる。
     */
    private suspend fun assignUnassignedTabsToProfileGroup() {
        combine(
            browserTabController.tabStoreState.map { state -> state.tabs.map { it.id to it.profileId } }
                .distinctUntilChanged(),
            tabGroupRepository.observeTabGroupAssignments(),
        ) { tabs, assignments ->
            val assignedTabIds = assignments
                .filter { it.groupId.isNotEmpty() }
                .map { it.tabId }
                .toSet()
            tabs.filter { (tabId, _) -> tabId !in assignedTabIds }
        }.collect { unassignedTabs ->
            unassignedTabs.forEach { (tabId, profileId) ->
                val tabProfileId = ProfileId(profileId.ifEmpty { ProfileId.DEFAULT.value })
                val groupId = tabGroupRepository.getGroupIdForExternalTab(tabProfileId)
                if (groupId != null) {
                    tabGroupRepository.assignTabToGroupIfUnassigned(tabId, groupId)
                }
            }
        }
    }

    /**
     * 拡張機能 (AdGuard 等) から chrome.tabs.create / onOpenOptionsPage で要求された
     * 新タブを生成する。
     *
     * ユーザーが「デフォルト」指定したタブグループ (isDefault=true) があれば、
     * createAndAppendTabWithSession より先に DB へグループ割当を書き込む。
     * これをしないと TabsScreenViewModel のウォッチャーが先に発火して
     * アクティブグループ (最初のグループになりがち) へ自動割当されてしまう。
     * 外部 Intent からのタブ作成 (BrowserApp.kt) と同じ手順。
     */
    private suspend fun createExtensionRequestedTab(
        url: String,
        active: Boolean,
    ): GeckoSession {
        val tabId = UUID.randomUUID().toString()
        // グループ割り当てとセッション生成の間に有効プロファイルが変わっても食い違わないよう、
        // プロファイルは一度だけ読んで両方に渡す
        val profileId = browserTabController.activeProfileId
        val groupId = tabGroupRepository.getGroupIdForExternalTab(profileId)
        if (groupId != null) {
            tabGroupRepository.assignTabToGroup(tabId, groupId)
        }
        return withContext(Dispatchers.Main) {
            val session = browserTabController.createSessionForProfile(profileId)
            val newTab = browserTabController.createAndAppendTabWithSession(
                session = session,
                tabId = tabId,
                initialUrl = url,
            )
            if (active) {
                browserTabController.selectTab(newTab.tabId)
            }
            session
        }
    }

    private suspend fun restoreTabs(): String {
        val currentSettings = viewModelStateFlow
            .map { state -> state.logicSettings }
            .filterNotNull()
            .first()

        return browserTabController.restoreTabs(
            homepageUrl = currentSettings.homepageUrl,
        ).also { tabId ->
            if (browserTabController.selectedTabId != tabId) {
                browserTabController.selectTab(tabId)
            }
            // setupComplete は browserTabController.restoreTabs() 内で complete 済み
        }
    }

    private fun ViewModelState.toBrowserAppUiState(): BrowserAppUiState? {
        val settings = logicSettings ?: return null
        val profileSwitcher = buildProfileSwitcher(profiles = profiles, tabCounts = profileTabCounts)
        return settings.toBrowserAppUiState(
            profileSwitcher = profileSwitcher,
            tabsProfileSwitcher = profileSwitcher.keepingTabsScreen(
                onSelect = ::switchProfileKeepingTabsScreen,
                onDelete = ::deleteProfileKeepingTabsScreen,
            ),
            tabs = tabUiStateOwner.resolve(browserTabs),
            extensionInstall = extensionInstall,
            callbacks = uiCallbacks,
        )
    }

    private suspend fun createMissingTabIfNotClosed(tabId: String) {
        /*
         * closeTab で閉じたタブは再作成しない。
         * NavDisplay の遷移アニメーション中に画面が残っている間に
         * 再コンポーズされてもホームページタブを作らないようにする。
         */
        if (browserTabController.findTab(tabId) != null || browserTabController.wasTabClosed(tabId)) return
        /*
         * プロセス死後の savedInstanceState 復元時は画面が compose される時点で
         * タブ復元がまだ完了していない。復元完了前に getOrCreateTab を呼ぶと、空の registry に
         * ホームページタブが sortOrder=0 で永続化されてしまう。
         * 復元完了を待ってから存在確認し、それでも存在しない場合のみ作成する。
         */
        browserTabController.restoreComplete.await()
        if (browserTabController.findTab(tabId) == null && !browserTabController.wasTabClosed(tabId)) {
            browserTabController.getOrCreateTab(
                tabId = tabId,
                homepageUrl = currentHomepageUrl(),
            )
        }
    }

    private fun buildProfileSwitcher(
        profiles: List<ProfileData>,
        tabCounts: Map<ProfileId, Int>,
    ): ProfileSwitcherUiState {
        return ProfileSwitcherUiState(
            activeProfileIcon = profiles.firstOrNull { it.isActive }?.icon ?: ProfileIcon.PERSON,
            profiles = profiles.map { profile ->
                ProfileSwitcherUiState.ProfileItem(
                    id = profile.id,
                    name = profile.name,
                    icon = profile.icon,
                    tabCount = tabCounts[profile.id] ?: 0,
                    isActive = profile.isActive,
                    deleteMenuEnabled = profile.id != ProfileId.DEFAULT,
                    listener = object : ProfileSwitcherUiState.ProfileItem.Listener {
                        override fun onSelect() {
                            switchProfile(profile.id)
                        }

                        override fun onRename(newName: String) {
                            viewModelScope.launch {
                                profileRepository.renameProfile(profile.id, newName)
                            }
                        }

                        override fun onChangeIcon(icon: ProfileIcon) {
                            viewModelScope.launch {
                                profileRepository.updateProfileIcon(profile.id, icon)
                            }
                        }

                        override fun onDelete() {
                            deleteProfile(profile.id)
                        }
                    },
                )
            },
            callbacks = profileCallbacks,
        )
    }

    private fun addProfile() {
        viewModelScope.launch {
            val profileCount = viewModelStateFlow.value.profiles.size
            profileRepository.addProfile(
                name = "プロファイル ${profileCount + 1}",
                icon = ProfileIcon.PERSON,
                sortOrder = profileCount,
            )
        }
    }

    private fun switchProfile(profileId: ProfileId) {
        if (browserTabController.activeProfileId == profileId) return
        viewModelScope.launch { switchProfileNow(profileId, ::notifySelectTab) }
    }

    /**
     * タブ一覧を開いたままプロファイルを切り替える。
     * 切り替え先のタブは背後の Browser だけ差し替え、Tabs destination は残す。
     */
    private fun switchProfileKeepingTabsScreen(profileId: ProfileId) {
        if (browserTabController.activeProfileId == profileId) return
        viewModelScope.launch { switchProfileNow(profileId, ::notifyReplaceSelectedBrowserTab) }
    }

    /**
     * プロファイルを切り替える。切り替え先にタブがあればそれを選択し、
     * 無ければ新規タブを作って背後の Browser をそれに差し替える。
     */
    private suspend fun switchProfileNow(
        profileId: ProfileId,
        notifySelectedTab: (String) -> Unit,
    ) {
        profileRepository.setActiveProfile(profileId)
        val existingTabId = browserTabController.tabStoreState.value.tabs
            .firstOrNull { it.profileId == profileId.value }
            ?.id
        val targetTabId = existingTabId ?: run {
            val tabId = UUID.randomUUID().toString()
            val groupId = tabGroupRepository.getGroupIdForExternalTab(profileId)
            if (groupId != null) {
                tabGroupRepository.assignTabToGroup(tabId, groupId)
            }
            createTabWithHomepage(
                tabId = tabId,
                insertAfterSelectedTab = false,
                profileId = profileId,
            ).tabId
        }
        browserTabController.selectTab(targetTabId)
        notifySelectedTab(targetTabId)
    }

    private fun notifySelectTab(tabId: String) {
        eventHandler.trySend { it.selectTab(tabId) }
    }

    private fun notifyReplaceSelectedBrowserTab(tabId: String) {
        eventHandler.trySend { it.replaceSelectedBrowserTab(tabId) }
    }

    /**
     * プロファイルを削除する。有効プロファイルならデフォルトへ切り替えてから、
     * 属するタブを閉じ、DB の行を消し、Gecko 側のサイトデータを削除する。
     */
    private fun deleteProfile(profileId: ProfileId) {
        deleteProfile(profileId, ::notifySelectTab)
    }

    /** タブ一覧を残したままプロファイルを削除する */
    private fun deleteProfileKeepingTabsScreen(profileId: ProfileId) {
        deleteProfile(profileId, ::notifyReplaceSelectedBrowserTab)
    }

    private fun deleteProfile(
        profileId: ProfileId,
        notifySelectedTab: (String) -> Unit,
    ) {
        if (profileId == ProfileId.DEFAULT) return
        viewModelScope.launch {
            if (browserTabController.activeProfileId == profileId) {
                switchProfileNow(ProfileId.DEFAULT, notifySelectedTab)
            }
            browserTabController.closeTabsOfProfile(profileId.value)
            // サイトデータ削除の前に、別 Activity のカスタムタブをその contextId から外す
            customTabProfileDeletionNotifier.notifyProfileDeleted(profileId)
            profileRepository.deleteProfile(profileId)
            val contextId = profileId.geckoContextId
            if (contextId != null) {
                runtime.storageController.clearDataForSessionContext(contextId)
            }
        }
    }

    /**
     * タブを指定プロファイルのデフォルトグループへ移動し、同じ URL を読み込み直す。
     * GeckoSession は contextId（プロファイル）ごとに固定で差し替えられないため、
     * 実装上は現在のタブを閉じて移動先プロファイルに同じ URL の新規タブを開き直す。
     */
    private fun moveTabToProfile(tabId: String, url: String, profileId: ProfileId) {
        viewModelScope.launch {
            val tab = browserTabController.tabStoreState.value.tabs.firstOrNull { it.id == tabId }
            if (tab == null || tab.profileId == profileId.value) return@launch
            val newTabId = UUID.randomUUID().toString()
            val groupId = tabGroupRepository.getGroupIdForExternalTab(profileId)
            if (groupId != null) {
                tabGroupRepository.assignTabToGroup(newTabId, groupId)
            }
            val session = browserTabController.createSessionForProfile(profileId)
            browserTabController.createAndAppendTabWithSession(
                session = session,
                tabId = newTabId,
                initialUrl = url,
            )
            profileRepository.setActiveProfile(profileId)
            browserTabController.selectTab(newTabId)
            eventHandler.trySend { it.selectTab(newTabId) }
            browserTabController.closeTabWithUndo(tabId, nextSelectedTabId = newTabId)
            browserTabController.confirmClosedTab()
        }
    }

    private suspend fun createTabWithHomepage(
        tabId: String,
        insertAfterSelectedTab: Boolean = true,
        profileId: ProfileId? = null,
    ): BrowserTab {
        return browserTabController.createAndAppendTab(
            tabId = tabId,
            initialUrl = currentHomepageUrl(),
            insertAfterSelectedTab = insertAfterSelectedTab,
            profileId = profileId,
        )
    }

    private suspend fun openExternalTab(request: NewTabRequest): String {
        val handoff = request.customTabHandoffToken?.let { token -> CustomTabHandoffStore.consume(token) }
        val requestedSession = handoff?.session
        // 載せるまでに画面が終わると、このセッションはどの Controller も破棄を通知しない
        var handedOffSessionAttached = false
        val newTab = try {
            setupComplete.await()
            val tabId = UUID.randomUUID().toString()
            // 要求から実際に載せるまでの間にコンテンツプロセスが停止していることがある。
            // 閉じたセッションを載せると SessionState 経由の復元へ落ちられない。
            val handedOffSession = requestedSession?.takeIf { it.isOpen }
            // 引き渡されたセッションは contextId が既に決まっているため、そのプロファイルへ載せる。
            // 有効プロファイルのグループへ入れると、一覧と実際の Cookie 分離が食い違う
            val activeProfileId = browserTabController.activeProfileId
            val targetProfileId = if (handedOffSession != null) {
                ProfileId.fromGeckoContextId(handedOffSession.settings.contextId)
            } else {
                activeProfileId
            }
            if (targetProfileId != activeProfileId) {
                profileRepository.setActiveProfile(targetProfileId)
            }
            val groupId = tabGroupRepository.getGroupIdForExternalTab(targetProfileId)
            if (groupId != null) {
                tabGroupRepository.assignTabToGroup(tabId, groupId)
            }
            if (handedOffSession != null) {
                // カスタムタブから引き渡されたセッションは開いたまま載せる。open→restoreState で
                // 復元すると読み込みが走り、ワンタイムトークンや POST 結果のページが壊れる。
                browserTabController.createAndAppendTabWithSession(
                    session = handedOffSession,
                    tabId = tabId,
                    initialUrl = request.url,
                ).also { tab ->
                    handedOffSessionAttached = true
                    // 載せた直後に強制終了されてもページを復元できるよう、
                    // 引き渡し先の delegate 経由で SessionState を保存し直す。
                    tab.session.flushSessionState()
                }
            } else {
                browserTabController.createAndAppendTab(
                    tabId = tabId,
                    initialUrl = request.url,
                    restoredSessionState = handoff?.sessionState,
                    initialReferrerUrl = request.referrerUrl,
                    insertAfterSelectedTab = false,
                    profileId = targetProfileId,
                )
            }
        } finally {
            if (requestedSession != null && !handedOffSessionAttached) {
                pageTranslationWebExtension.unregisterSession(requestedSession)
                translatorApiWebExtension.unregisterSession(requestedSession)
            }
        }
        registerExternalTab(newTab.tabId, request.url)
        return newTab.tabId
    }

    private suspend fun openUrlInNewTab(url: String): String {
        val tabId = UUID.randomUUID().toString()
        val profileId = browserTabController.activeProfileId
        val groupId = tabGroupRepository.getGroupIdForExternalTab(profileId)
        if (groupId != null) {
            tabGroupRepository.assignTabToGroup(tabId, groupId)
        }
        return browserTabController.createAndAppendTab(
            tabId = tabId,
            initialUrl = url,
            profileId = profileId,
        ).tabId
    }

    private suspend fun openTabFromOpener(url: String, referrerUrl: String?, openerTabId: String): String {
        val tabId = UUID.randomUUID().toString()
        assignTabToOpenerGroup(tabId = tabId, openerTabId = openerTabId)
        return browserTabController.createAndAppendTab(
            tabId = tabId,
            initialUrl = url,
            openerTabId = openerTabId,
            initialReferrerUrl = referrerUrl,
        ).tabId
    }

    private fun createTabForNewSession(url: String, openerTabId: String): BrowserTab {
        val newTab = browserTabController.createTabForNewSession(
            initialUrl = url,
            openerTabId = openerTabId,
        )
        viewModelScope.launch {
            assignTabToOpenerGroup(tabId = newTab.tabId, openerTabId = openerTabId)
        }
        return newTab
    }

    private suspend fun assignTabToOpenerGroup(tabId: String, openerTabId: String) {
        val openerGroupId = tabGroupRepository.observeTabGroupAssignments()
            .first()
            .find { it.tabId == openerTabId }
            ?.groupId
            ?.takeIf { it.isNotEmpty() }
            ?.let { TabGroupId(it) }
        if (openerGroupId != null) {
            tabGroupRepository.assignTabToGroup(tabId, openerGroupId)
        }
    }

    private val externalTabPreviousTabs = mutableMapOf<String, String?>()
    private val externalTabInitialUrlByTabId = mutableMapOf<String, String>()
    private val externalTabIdsFlow = MutableStateFlow<Set<String>>(setOf())
    private val externalTabInitialUrlsFlow = MutableStateFlow<Map<String, String>>(mapOf())
    private val externalTabCleanupMutex = Mutex()
    private var externalTabFinishCleanupJob: Deferred<Unit>? = null

    private val mainBrowserSession = MainBrowserSession(
        tabController = browserTabController,
        sessionLifecycleController = browserSessionLifecycleController,
        externalTabIds = externalTabIdsFlow.asStateFlow(),
        externalTabInitialUrls = externalTabInitialUrlsFlow.asStateFlow(),
    ).also { mainBrowserSessionHolder.attach(it) }

    /**
     * 外部タブ登録時に呼ぶ。呼び出し時点の selectedTabId（= 外部タブ開封前のタブ）を記録する。
     * [selectTab] より前に呼び出すこと。
     */
    private fun registerExternalTab(tabId: String, initialUrl: String) {
        externalTabPreviousTabs[tabId] = browserTabController.selectedTabId
        externalTabInitialUrlByTabId[tabId] = initialUrl
        externalTabIdsFlow.update { it + tabId }
        externalTabInitialUrlsFlow.update { it + (tabId to initialUrl) }
    }

    /**
     * 外部ダウンロードタブの確認ダイアログで確定/キャンセルされた後に呼ぶ。
     * viewModelScope でタブ閉鎖を完了し、遷移先タブ ID を UI に通知する。
     */
    private fun resolveExternalDownloadDialog(tabId: String) {
        viewModelScope.launch {
            val targetTabId = finishExternalDownloadTab(tabId)
            eventHandler.trySend { it.onExternalDownloadTabClosed(targetTabId) }
        }
    }

    /**
     * 外部ダウンロードタブの確認ダイアログで確定/キャンセルされた後に呼ぶ。
     * タブを閉じ、デフォルトグループの最後のタブへ遷移するためのタブ ID を返す。
     */
    private suspend fun finishExternalDownloadTab(tabId: String): String? {
        return externalTabCleanupMutex.withLock {
            if (!externalTabPreviousTabs.containsKey(tabId)) {
                return@withLock null
            }
            val activeProfileId = browserTabController.activeProfileId
            val defaultGroupId = tabGroupRepository.getDefaultGroupId(activeProfileId)
            // 遷移先は有効プロファイルのタブから選ぶ。全タブへ倒すと別プロファイルの Cookie を持つ
            // セッションが表示される
            val storeState = browserTabController.tabStoreState.value
            val tabsInActiveProfile = storeState.tabs.filter { it.profileId == activeProfileId.value }
            val targetTabId = ExternalDownloadTabNavigationPolicy.resolveTargetTabAfterClosingExternalDownload(
                state = storeState.copy(tabs = tabsInActiveProfile),
                defaultGroupId = defaultGroupId?.value,
                excludingTabId = tabId,
            ) ?: createExternalTabReplacement(activeProfileId)
            externalTabPreviousTabs.remove(tabId)
            externalTabInitialUrlByTabId.remove(tabId)
            externalTabIdsFlow.update { it - tabId }
            externalTabInitialUrlsFlow.update { it - tabId }
            browserTabController.closeTabWithUndo(tabId, nextSelectedTabId = targetTabId)
            browserTabController.confirmClosedTab()
            targetTabId
        }
    }

    /**
     * 外部タブをバックで閉じる際に遷移すべきタブ ID を返す。
     * 外部タブを開く前のタブが存在すればそれを、なければ他の任意のタブを返す。
     * 他にタブが存在しない場合は null。
     */
    private fun resolveBackTargetForExternalTab(tabId: String): String? {
        val previousTabId = externalTabPreviousTabs[tabId]
        return if (previousTabId != null && browserTabController.findTab(previousTabId) != null) {
            previousTabId
        } else {
            browserTabController.tabs.firstOrNull { it.tabId != tabId }?.tabId
        }
    }

    /**
     * Activity 終了時に永続化から外すべき外部タブ情報を返す。
     * システム既定の戻る処理を使うため、UI 側で BackHandler は消費しない。
     */
    private fun snapshotSelectedExternalTabFinishCleanup(): ExternalTabFinishCleanup? {
        val selectedTabId = browserTabController.selectedTabId ?: return null
        if (!externalTabPreviousTabs.containsKey(selectedTabId)) {
            return null
        }
        return ExternalTabFinishCleanup(
            tabId = selectedTabId,
            nextSelectedTabId = resolveBackTargetForExternalTab(selectedTabId),
        )
    }

    /**
     * Activity が閉じる直前に外部タブだけを永続化から外す。
     * 先に保留中の保存を流し切ってから DB から削除し、次回起動時に復元されないようにする。
     *
     * 戻る操作の observer と Activity の onDestroy の両方から呼ばれる。実処理は IO のジョブに
     * 一本化し、後から来た呼び出しはそのジョブの完了だけを待つ。
     * [finishExternalDownloadTab] との競合は、メモリ上の外部タブ情報をメインスレッドで先に
     * 消すことで防ぐ（あちらは登録の有無を見て何もしない）。
     *
     * ジョブは Activity 終了後も走り切る必要があるため、viewModelScope ではなく
     * プロセス寿命のスコープで起動する。launch だと DB 削除の失敗が未捕捉例外として
     * プロセスを落とすため、async にして呼び出し元の await へ例外を返す。
     */
    private suspend fun cleanupSelectedExternalTabOnActivityFinishIfNeeded() {
        val runningJob = externalTabFinishCleanupJob?.takeIf { it.isActive }
        if (runningJob != null) {
            runningJob.await()
            return
        }
        val cleanup = snapshotSelectedExternalTabFinishCleanup() ?: return
        externalTabPreviousTabs.remove(cleanup.tabId)
        externalTabInitialUrlByTabId.remove(cleanup.tabId)
        externalTabIdsFlow.update { it - cleanup.tabId }
        externalTabInitialUrlsFlow.update { it - cleanup.tabId }
        // 保存キューへの登録までを呼び出し時点で済ませ、作り直された画面の復元より後ろに回らないようにする。
        // 実処理はキューを回すコルーチン（IO）で行うため、ここで dispatcher を切り替える必要はない。
        val job = applicationScope.async(start = CoroutineStart.UNDISPATCHED) {
            browserTabController.withPersistenceLock {
                tabRepository.closeTab(cleanup.tabId, cleanup.nextSelectedTabId)
            }
        }
        externalTabFinishCleanupJob = job
        job.await()
    }

    private suspend fun createExternalTabReplacement(activeProfileId: ProfileId): String {
        val newTabId = UUID.randomUUID().toString()
        val newTabGroupId = tabGroupRepository.getGroupIdForExternalTab(activeProfileId)
        if (newTabGroupId != null) {
            tabGroupRepository.assignTabToGroup(newTabId, newTabGroupId)
        }
        return createTabWithHomepage(
            tabId = newTabId,
            insertAfterSelectedTab = false,
            profileId = activeProfileId,
        ).tabId
    }

    private fun currentHomepageUrl(): String {
        return viewModelStateFlow.value.logicSettings?.homepageUrl ?: "https://www.google.com"
    }

    override fun onCleared() {
        super.onCleared()
        extensionRuntime.close()
        mainBrowserSessionHolder.detach(mainBrowserSession)
        browserTabController.close()
    }
}

private fun BrowserLogicSettings.toBrowserAppUiState(
    profileSwitcher: ProfileSwitcherUiState,
    tabsProfileSwitcher: ProfileSwitcherUiState,
    tabs: Map<String, GeckoBrowserTabUiState>,
    extensionInstall: BrowserAppUiState.ExtensionInstallUiState,
    callbacks: BrowserAppUiState.Callbacks,
): BrowserAppUiState = BrowserAppUiState(
    themeMode = themeMode,
    homepageUrl = homepageUrl,
    searchTemplate = searchTemplate,
    translationProvider = translationProvider,
    geminiNanoModelKey = geminiNanoModelKey,
    geminiNanoSemanticSearchModelKey = geminiNanoSemanticSearchModelKey,
    semanticSearchProvider = semanticSearchProvider,
    googleAiStudioApiKey = googleAiStudioApiKey,
    profileSwitcher = profileSwitcher,
    tabsProfileSwitcher = tabsProfileSwitcher,
    tabs = tabs,
    extensionInstall = extensionInstall,
    callbacks = callbacks,
)

private fun ResolvedBrowserSettings.toLogicSettings(): BrowserLogicSettings = BrowserLogicSettings(
    themeMode = themeMode,
    homepageUrl = homepageUrl,
    searchTemplate = searchTemplate,
    translationProvider = translationProvider,
    geminiNanoModelKey = geminiNanoModelKey,
    geminiNanoSemanticSearchModelKey = geminiNanoSemanticSearchModelKey,
    semanticSearchProvider = semanticSearchProvider,
    googleAiStudioApiKey = googleAiStudioApiKey,
    enableThirdPartyCa = enableThirdPartyCa,
)

private fun SiteGeolocationState.toGeolocationMode(): MockLocationWebExtension.GeolocationMode {
    return when (this) {
        SiteGeolocationState.SITE_GEOLOCATION_DENY -> MockLocationWebExtension.GeolocationMode.DENY
        SiteGeolocationState.SITE_GEOLOCATION_REAL -> MockLocationWebExtension.GeolocationMode.REAL
        else -> MockLocationWebExtension.GeolocationMode.MOCK
    }
}

/**
 * タブ一覧上のプロファイル操作は、Tabs destination を残す通知へ差し替える。
 * 名前変更とアイコン変更は画面遷移を伴わないため元の listener のままにする。
 */
private fun ProfileSwitcherUiState.keepingTabsScreen(
    onSelect: (ProfileId) -> Unit,
    onDelete: (ProfileId) -> Unit,
): ProfileSwitcherUiState {
    return copy(
        profiles = profiles.map { profile ->
            val listener = profile.listener
            profile.copy(
                listener = object : ProfileSwitcherUiState.ProfileItem.Listener {
                    override fun onSelect() {
                        onSelect(profile.id)
                    }

                    override fun onRename(newName: String) {
                        listener.onRename(newName)
                    }

                    override fun onChangeIcon(icon: ProfileIcon) {
                        listener.onChangeIcon(icon)
                    }

                    override fun onDelete() {
                        onDelete(profile.id)
                    }
                },
            )
        },
    )
}
