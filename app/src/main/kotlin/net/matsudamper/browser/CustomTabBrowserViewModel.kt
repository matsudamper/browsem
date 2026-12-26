package net.matsudamper.browser

import androidx.annotation.VisibleForTesting
import androidx.browser.customtabs.CustomTabsSessionToken
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import net.matsudamper.browser.core.TabStoreState
import net.matsudamper.browser.data.ProfileData
import net.matsudamper.browser.data.ProfileIcon
import net.matsudamper.browser.data.ProfileId
import net.matsudamper.browser.data.ProfileRepository
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.TabRepository
import net.matsudamper.browser.data.WebAppRepository
import net.matsudamper.browser.data.history.HistoryRepository
import net.matsudamper.browser.data.resolvedBrowserSettings
import net.matsudamper.browser.data.resolvedHomepageUrl
import net.matsudamper.browser.data.websuggestion.WebSuggestionRepository
import net.matsudamper.browser.feature.media.MediaWebExtension
import net.matsudamper.browser.feature.translatorapi.TranslatorApiWebExtension
import net.matsudamper.browser.screen.browser.UrlBarSuggestionsStateOwner
import net.matsudamper.browser.translate.PageTranslationWebExtension
import net.matsudamper.browser.ui.browser.BrowserScreenUiState
import net.matsudamper.browser.ui.browser.UrlBarSuggestionsUiState
import net.matsudamper.browser.ui.tabs.ProfileSwitcherUiState
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession

/**
 * カスタムタブのタブ管理を保持する ViewModel。
 *
 * 画面回転などの構成変更で Activity が作り直されても GeckoSession を開いたまま維持する。
 * `window.open` から引き渡されたセッションは URL の再読み込みで作り直せないため、
 * Activity 側で保持すると構成変更で内容が失われる。
 *
 * カスタムタブは一時的なセッションのため、タブ状態は DB に永続化しない。
 */
internal data class CustomTabUiState(
    val settings: BrowserSettingsUiState,
    /** 表示するタブ。最初のタブを載せ終えるまでは null */
    val tab: GeckoBrowserTabUiState?,
    val profileSwitcher: ProfileSwitcherUiState,
    val urlBarSuggestions: UrlBarSuggestionsUiState,
    val browserScreenCallbacks: BrowserScreenUiState.Callbacks,
    val callbacks: Callbacks,
) {
    @Stable
    interface Callbacks {
        /** 画面を表示できる状態になったら呼ぶ。タブが無ければ最初のタブを作成する */
        suspend fun onCreateInitialTab()
        fun onMoveTabToProfile(tabId: String, url: String, profileId: ProfileId)

        /** 別画面へ渡したポップアップが生きている間、開いた元のタブを止めないよう保持し直す */
        fun onRetainOpenersOfLivePopups()

        fun findTabSecurityInfo(tabId: String): TabSecurityInfo?

        /** window.open の要求を別のカスタムタブへ渡し、Gecko へ返すセッションを作成する */
        fun onOpenPopup(uri: String, openerTabId: String): GeckoSession

        /**
         * タブのセッションを本体ブラウザへ引き渡す準備をし、引き渡しトークンを返す。
         * 呼ぶ前にタブの表示を composition から外しておくこと。外す前に渡すと、引き渡し先が
         * 張り直した delegate や拡張機能のセッション登録を、この画面の破棄が後から解除してしまう。
         */
        suspend fun onHandOffTabToMainBrowser(tabId: String): String?
    }
}

/**
 * @param initialUrl 起動 Intent の URL。空のときはホームページを開く
 * @param handoffToken window.open から引き渡されたセッションを取り出すためのトークン
 */
internal data class CustomTabLaunchRequest(
    val initialUrl: String,
    val customTabsSessionToken: CustomTabsSessionToken?,
    val handoffToken: String?,
)

internal class CustomTabBrowserViewModel(
    tabRepository: TabRepository,
    private val runtime: GeckoRuntime,
    private val launchRequest: CustomTabLaunchRequest,
    private val settingsRepository: SettingsRepository,
    historyRepository: HistoryRepository,
    webSuggestionRepository: WebSuggestionRepository,
    webAppRepository: WebAppRepository,
    private val customTabsWarmupStore: CustomTabsWarmupStore,
    private val webAuthnCompatStartup: WebAuthnCompatStartup,
    pageServices: BrowserTabPageServices,
    private val mediaWebExtension: MediaWebExtension,
    private val pageTranslationWebExtension: PageTranslationWebExtension,
    private val translatorApiWebExtension: TranslatorApiWebExtension,
    applicationScope: CoroutineScope,
    private val backgroundSessionSuspender: BackgroundSessionSuspender,
    private val profileRepository: ProfileRepository,
    private val profileDeletionNotifier: CustomTabProfileDeletionNotifier,
) : ViewModel() {
    private val browserTabController = BrowserTabController(
        tabRepository = tabRepository,
        tabGroupRepository = null,
        profileRepository = profileRepository,
        isSinglePage = true,
        persistenceScope = applicationScope,
    )
    private val browserSessionLifecycleController = BrowserSessionLifecycleController(runtime)
    private val tabUiStateOwner = GeckoBrowserTabUiStateOwner(
        sessionLifecycleController = browserSessionLifecycleController,
        pageServices = pageServices,
    )

    val eventHandler = Channel<(Event) -> Unit>(Channel.UNLIMITED)

    interface Event {
        fun closeScreen()

        /** [handoffToken] を載せて、window.open の子を表示するカスタムタブを起動する */
        fun startCustomTabForWindowOpen(handoffToken: String)
    }

    private val windowOpenCustomTabLauncher = WindowOpenCustomTabLauncher(
        browserTabController = browserTabController,
        browserSessionLifecycleController = browserSessionLifecycleController,
        startCustomTab = { handoffToken ->
            eventHandler.trySend { it.startCustomTabForWindowOpen(handoffToken) }
        },
    )

    // 取り出したセッションはタブへ載せるまでどこからも参照されない。設定の読み込み待ちなどで
    // 載せる前に画面が終わると、開いたままのセッションと opener の保持が残るため、
    // 載せるまでの間はこの ViewModel が持ち主になる。
    private var pendingHandoff = launchRequest.handoffToken?.let { WindowOpenHandoffStore.consume(it) }

    /**
     * プロセスごと終了したあと OS がタスクを作り直すと、ストアは空でセッションを取り出せない。
     * opener も道連れに失われているため復元しようがなく、ホームページに化けるくらいなら閉じる。
     */
    private val isHandoffLost: Boolean = launchRequest.handoffToken != null && pendingHandoff == null

    private val onProfileDeleted: suspend (ProfileId) -> Unit = { deletedProfileId ->
        moveTabsOffDeletedProfile(deletedProfileId)
    }

    private val profileCallbacks = object : ProfileSwitcherUiState.Callbacks {
        override fun onAddProfile() {
            addProfile()
        }
    }

    /**
     * 履歴サジェストに使うプロファイル。
     * タブがあるときはその contextId を使い、移動や引き渡されたポップアップでも本体の有効プロファイルには寄せない。
     * タブを載せる前だけ、これから開く有効プロファイルに合わせる。
     */
    private val displayedProfileId: StateFlow<ProfileId> = combine(
        browserTabController.tabStoreState,
        profileRepository.observeProfiles(),
    ) { store, profiles ->
        currentProfileId(store, profiles)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ProfileId.DEFAULT,
    )

    private val urlBarSuggestionsStateOwner = UrlBarSuggestionsStateOwner(
        scope = viewModelScope,
        historyRepository = historyRepository,
        settingsRepository = settingsRepository,
        webSuggestionRepository = webSuggestionRepository,
        webAppRepository = webAppRepository,
        // 選択中タブの contextId。本体の有効プロファイルへ切り替えても、このタブの履歴だけを出す
        activeProfileIdFlow = displayedProfileId,
    )

    private val uiCallbacks = object : CustomTabUiState.Callbacks {
        override suspend fun onCreateInitialTab() {
            createInitialTabIfNeeded()
        }

        override fun onMoveTabToProfile(tabId: String, url: String, profileId: ProfileId) {
            moveTabToProfile(tabId, url, profileId)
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

        override fun onOpenPopup(uri: String, openerTabId: String): GeckoSession {
            return windowOpenCustomTabLauncher.open(uri = uri, openerTabId = openerTabId)
        }

        override suspend fun onHandOffTabToMainBrowser(tabId: String): String? {
            val tab = browserTabController.findTab(tabId) ?: return null
            val sessionState = tab.flushAndCaptureSessionState()
            val handedOffSession = browserTabController.handOffSession(tab)
            // GeckoSession は Intent に載せられないため、プロセス内ストアへ預けてトークンのみを渡す
            return CustomTabHandoffStore.store(
                session = handedOffSession,
                sessionState = sessionState,
                onDiscard = {
                    pageTranslationWebExtension.unregisterSession(it)
                    translatorApiWebExtension.unregisterSession(it)
                },
            )
        }
    }

    /**
     * メニューに出すプロファイルで強調するのはこのタブの contextId で、
     * 本体ブラウザの有効プロファイルとは別に持つ。
     */
    val uiState: StateFlow<CustomTabUiState?> = combine(
        settingsRepository.settings,
        profileRepository.observeProfiles(),
        profileRepository.observeTabCounts(),
        browserTabController.tabStoreState,
        urlBarSuggestionsStateOwner.urlBarSuggestions,
    ) { settings, profiles, tabCounts, store, urlBarSuggestions ->
        val tabs = browserTabController.tabs
        val activeTab = tabs.firstOrNull { it.tabId == store.selectedTabId } ?: tabs.firstOrNull()
        CustomTabUiState(
            settings = settings.resolvedBrowserSettings().toBrowserSettingsUiState(),
            tab = activeTab?.let { tabUiStateOwner.resolve(it) },
            profileSwitcher = buildProfileSwitcher(
                profiles = profiles,
                tabCounts = tabCounts,
                currentProfileId = currentProfileId(store, profiles),
            ),
            urlBarSuggestions = urlBarSuggestions,
            browserScreenCallbacks = urlBarSuggestionsStateOwner.callbacks,
            callbacks = uiCallbacks,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )

    init {
        if (isHandoffLost) {
            eventHandler.trySend { it.closeScreen() }
        }
        profileDeletionNotifier.addListener(onProfileDeleted)
        viewModelScope.launch {
            profileRepository.createDefaultProfileIfEmpty()
        }
        viewModelScope.launch {
            settingsRepository.settings
                .map { it.enableThirdPartyCa }
                .distinctUntilChanged()
                .collect { enableThirdPartyCa ->
                    runtime.settings.setEnterpriseRootsEnabled(enableThirdPartyCa)
                }
        }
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

    @VisibleForTesting
    internal fun browserTabControllerForTesting(): BrowserTabController = browserTabController

    private suspend fun createInitialTabIfNeeded() {
        if (isHandoffLost) return
        // BrowserAppShell の外側ナビ（サイトの設定など）で Root が一時的に外れるため、
        // 既存タブを再利用する。プロファイル移動でタブを差し替えたあとも、ここで作り直さない。
        if (browserTabController.tabs.isNotEmpty()) return
        webAuthnCompatStartup.awaitReady()
        val initialUrl = launchRequest.initialUrl.takeIf { it.isNotBlank() }
            ?: settingsRepository.settings.first().resolvedHomepageUrl()
        val handoff = pendingHandoff
        val prewarmedSession = if (handoff != null) {
            null
        } else {
            launchRequest.customTabsSessionToken?.let { token ->
                customTabsWarmupStore.consumePreparedSession(
                    token = token,
                    launchUrl = initialUrl,
                )
            }
        }
        // プロファイルの読み出し中に画面が終わると、ストアから取り出したセッションは
        // タブにもストアにも残らず開きっぱなしになる。載せていないときだけ閉じる。
        var attachedPrewarmedSession = false
        try {
            profileRepository.createDefaultProfileIfEmpty()
            val activeProfileId = profileRepository.observeProfiles().first()
                .firstOrNull { it.isActive }?.id ?: ProfileId.DEFAULT
            when {
                handoff != null -> {
                    browserTabController.createTabWithHandedOffPopupSession(
                        session = handoff.session,
                        tabId = handoff.tabId,
                        // 待機中に遷移していることがあるため、載せる直前に読む。
                        // window.open() の URL 省略で空になり得るので、ホームページで補わない。
                        initialUrl = handoff.holdingDelegate.latestLocation ?: handoff.initialUrl,
                    )
                    // 暫定 delegate は起動元の Activity を捕まえているため、載せたら参照を手放す。
                    pendingHandoff = null
                    if (handoff.holdingDelegate.isCloseRequested) {
                        eventHandler.trySend { it.closeScreen() }
                    }
                }

                prewarmedSession != null &&
                    ProfileId.fromGeckoContextId(prewarmedSession.settings.contextId) == activeProfileId -> {
                    browserTabController.createAndAppendTabWithSession(
                        session = prewarmedSession,
                        initialUrl = initialUrl,
                    )
                    attachedPrewarmedSession = true
                }

                else -> {
                    browserTabController.createAndAppendTab(
                        initialUrl = initialUrl,
                        profileId = activeProfileId,
                    )
                }
            }
        } finally {
            if (!attachedPrewarmedSession && prewarmedSession != null && prewarmedSession.isOpen) {
                prewarmedSession.close()
            }
        }
    }

    /**
     * このカスタムタブを指定プロファイルで開き直す。
     * GeckoSession の contextId は open 後に変えられないため、同じ URL のセッションを作り直す。
     * 本体ブラウザの有効プロファイルは変えない。
     */
    private fun moveTabToProfile(tabId: String, url: String, profileId: ProfileId) {
        viewModelScope.launch {
            moveTabToProfileNow(tabId, url, profileId)
        }
    }

    private suspend fun moveTabToProfileNow(tabId: String, url: String, profileId: ProfileId) {
        val tab = browserTabController.findTab(tabId) ?: return
        if (ProfileId.fromGeckoContextId(tab.session.settings.contextId) == profileId) return
        val pageUrl = url.ifBlank { tab.currentUrl }.ifBlank { "about:blank" }
        val newTab = browserTabController.createAndAppendTab(
            initialUrl = pageUrl,
            profileId = profileId,
            insertAfterSelectedTab = false,
        )
        browserTabController.selectTab(newTab.tabId)
        browserTabController.closeTabWithUndo(tabId, nextSelectedTabId = newTab.tabId)
        browserTabController.confirmClosedTab()
    }

    private fun buildProfileSwitcher(
        profiles: List<ProfileData>,
        tabCounts: Map<ProfileId, Int>,
        currentProfileId: ProfileId,
    ): ProfileSwitcherUiState {
        val currentProfile = profiles.firstOrNull { it.id == currentProfileId }
        return ProfileSwitcherUiState(
            activeProfileIcon = currentProfile?.icon ?: ProfileIcon.PERSON,
            profiles = profiles.map { profile ->
                ProfileSwitcherUiState.ProfileItem(
                    id = profile.id,
                    name = profile.name,
                    icon = profile.icon,
                    tabCount = tabCounts[profile.id] ?: 0,
                    isActive = profile.id == currentProfileId,
                    // 削除は他画面のセッションも閉じる必要がある。このコントローラーだけでは止められない
                    deleteMenuEnabled = false,
                    listener = object : ProfileSwitcherUiState.ProfileItem.Listener {
                        override fun onSelect() {
                            moveSelectedTabToProfile(profile.id)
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

                        override fun onDelete() = Unit
                    },
                )
            },
            callbacks = profileCallbacks,
        )
    }

    private fun currentProfileId(
        store: TabStoreState,
        profiles: List<ProfileData>,
    ): ProfileId {
        val tabProfileId = store.selectedTabId?.let { selectedId ->
            store.tabs.firstOrNull { it.id == selectedId }?.profileId
        }
        if (tabProfileId != null) return ProfileId(tabProfileId)
        return profiles.firstOrNull { it.isActive }?.id ?: ProfileId.DEFAULT
    }

    /**
     * 削除されたプロファイルのセッションをデフォルトへ開き直す。
     * contextId は差し替えられないため、サイトデータ削除の前にこのセッションを手放す。
     */
    private suspend fun moveTabsOffDeletedProfile(profileId: ProfileId) {
        val targets = browserTabController.tabs
            .filter { ProfileId.fromGeckoContextId(it.session.settings.contextId) == profileId }
            .map { it.tabId to it.currentUrl }
        targets.forEach { (tabId, url) ->
            moveTabToProfileNow(tabId, url, ProfileId.DEFAULT)
        }
    }

    private fun moveSelectedTabToProfile(profileId: ProfileId) {
        val tab = browserTabController.tabs.firstOrNull { it.tabId == browserTabController.selectedTabId }
            ?: browserTabController.tabs.firstOrNull()
            ?: return
        moveTabToProfile(tab.tabId, tab.currentUrl, profileId)
    }

    private fun addProfile() {
        viewModelScope.launch {
            val profileCount = profileRepository.observeProfiles().first().size
            profileRepository.addProfile(
                name = "プロファイル ${profileCount + 1}",
                icon = ProfileIcon.PERSON,
                sortOrder = profileCount,
            )
        }
    }

    override fun onCleared() {
        profileDeletionNotifier.removeListener(onProfileDeleted)
        pendingHandoff?.session?.let { session ->
            HandedOffPopupRegistry.unregister(session)
            if (session.isOpen) {
                session.close()
            }
        }
        pendingHandoff = null
        browserTabController.close()
    }
}
