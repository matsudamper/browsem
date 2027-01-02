package net.matsudamper.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.defaultPopTransitionSpec
import androidx.navigation3.ui.defaultTransitionSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import net.matsudamper.browser.data.BackupRepository
import net.matsudamper.browser.data.ProfileId
import net.matsudamper.browser.data.TabGroupId
import net.matsudamper.browser.data.extractSiteHost
import net.matsudamper.browser.data.forminput.parseFormInputPageKey
import net.matsudamper.browser.navigation.AddressEditNavContent
import net.matsudamper.browser.navigation.AddressesNavContent
import net.matsudamper.browser.navigation.AppDestination
import net.matsudamper.browser.navigation.BackupProgressNavContent
import net.matsudamper.browser.navigation.BrowserNavDestination
import net.matsudamper.browser.navigation.CrashLogDetailNavContent
import net.matsudamper.browser.navigation.CrashLogsNavContent
import net.matsudamper.browser.navigation.DownloadsNavContent
import net.matsudamper.browser.navigation.ExtensionSettingsNavContent
import net.matsudamper.browser.navigation.ExtensionsNavContent
import net.matsudamper.browser.navigation.HistoryNavContent
import net.matsudamper.browser.navigation.NavController
import net.matsudamper.browser.navigation.PendingDownloadsOpenRequest
import net.matsudamper.browser.navigation.SettingsNavContent
import net.matsudamper.browser.navigation.SiteFormInputFieldNavContent
import net.matsudamper.browser.navigation.SiteFormInputPathNavContent
import net.matsudamper.browser.navigation.SiteFormInputPathsNavContent
import net.matsudamper.browser.navigation.SiteSettingsListNavContent
import net.matsudamper.browser.navigation.SiteSettingsNavContent
import net.matsudamper.browser.navigation.WebAppsNavContent
import net.matsudamper.browser.screen.browser.BrowserScreenViewModel
import net.matsudamper.browser.screen.tab.TabsScreenViewModel
import net.matsudamper.browser.ui.browser.BrowserContentLoadingIndicator
import net.matsudamper.browser.ui.browser.BrowserScreen
import net.matsudamper.browser.ui.common.BrowserTheme
import net.matsudamper.browser.ui.tabs.TabsScreen
import net.matsudamper.browser.ui.tabs.TabsScreenTransitionDefaults
import net.matsudamper.browser.ui.tabs.TabsScreenTransitionState
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun BrowserApp(
    uiState: BrowserAppUiState?,
    eventHandler: ReceiveChannel<(BrowserViewModel.Event) -> Unit>,
    newTabUrlFlow: Flow<NewTabRequest>,
    openDownloadsFlow: Flow<OpenDownloadsRequest>,
    onOpenDownloadsRequestConsumed: (String) -> Unit,
    onRequestDownloadNotificationPermission: suspend () -> Unit,
) {
    if (uiState == null) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
    } else {
        BrowserTheme(themeMode = uiState.themeMode) {
            // 履歴・ダウンロード画面から URL を開く際、内側ナビのタブ選択が必要。
            // MainBrowserContent がコンポジションに戻ってから消費される。
            val selectTabRequester = remember { SelectTabRequester() }
            // uiState を直接キャプチャすると更新のたびにラムダが作り直され、
            // BrowserAppShell の外部タブ要求の収集が再起動して処理中の要求が失われる
            val callbacks = uiState.callbacks
            BrowserAppShell(
                findTabSecurityInfo = callbacks::findTabSecurityInfo,
                openDownloadsFlow = openDownloadsFlow,
                onOpenDownloadsRequestConsumed = onOpenDownloadsRequestConsumed,
                newTabUrlFlow = newTabUrlFlow,
                onExternalTabRequest = { request ->
                    selectTabRequester.request(callbacks.onOpenExternalTab(request))
                },
                onNavigateToUrl = { url ->
                    selectTabRequester.request(callbacks.onOpenUrlInNewTab(url))
                },
            ) { outerNavActions ->
                MainBrowserContent(
                    uiState = uiState,
                    eventHandler = eventHandler,
                    onRequestDownloadNotificationPermission = onRequestDownloadNotificationPermission,
                    outerNavActions = outerNavActions,
                    selectTabRequester = selectTabRequester,
                )
            }
        }
    }
}

/**
 * 本体ブラウザ / WebApp / CustomTab の全モードで共有する外側シェル。
 * 全画面系の navEntry (Settings, SiteSettings, …) をここに集約し、
 * [rootContent] がモード別の内容を描画する。
 *
 * @param onNavigateToUrl 履歴やダウンロードからURLを開く際のコールバック。
 *   呼び出し側がタブ作成と内側ナビの更新を行う。
 *   タブ UI を持たない WebApp / CustomTab では null を渡す。この場合 URL タップは
 *   何もしない（画面も閉じない）。
 * @param onExternalTabRequest 外部 Intent から新規タブを開く際のコールバック。
 *   呼び出し側がタブ作成と内側ナビの更新を行う。受信時に外側スタックは Root まで戻す。
 */
@Composable
internal fun BrowserAppShell(
    findTabSecurityInfo: (tabId: String) -> TabSecurityInfo?,
    openDownloadsFlow: Flow<OpenDownloadsRequest>? = null,
    onOpenDownloadsRequestConsumed: ((String) -> Unit)? = null,
    newTabUrlFlow: Flow<NewTabRequest>? = null,
    onExternalTabRequest: (suspend (NewTabRequest) -> Unit)? = null,
    onNavigateToUrl: (suspend (url: String) -> Unit)? = null,
    rootContent: @Composable (outerNavActions: OuterNavActions) -> Unit,
) {
    val outerBackStack = rememberNavBackStack(AppDestination.Root)
    val outerNavActions = remember(outerBackStack) { OuterNavActions(outerBackStack) }

    /*
     * ナビゲーションはバックスタックが変わるまで画面の中身を使い回すため、
     * 直接キャプチャした値は画面を作った時点のまま更新されない
     */
    val currentRootContent by rememberUpdatedState(rootContent)
    val pendingDownloadsOpenRequest = PendingDownloadsOpenRequest(
        isRequested = rememberSaveable { mutableStateOf(false) },
        highlightWorkerId = rememberSaveable { mutableStateOf<String?>(null) },
        requestId = rememberSaveable { mutableStateOf<String?>(null) },
        consumeByWorkerIdEntries = rememberSaveable { mutableStateOf(listOf<Pair<String, String>>()) },
    )
    if (openDownloadsFlow != null) {
        LaunchedEffect(openDownloadsFlow) {
            openDownloadsFlow.onEach { request ->
                pendingDownloadsOpenRequest.highlightWorkerId.value = request.workerId
                pendingDownloadsOpenRequest.requestId.value = request.requestId
                pendingDownloadsOpenRequest.isRequested.value = true
                val existingIndex = outerBackStack.indexOfLast { it is AppDestination.Downloads }
                    .takeIf { it >= 0 }
                if (existingIndex == null) {
                    outerBackStack.add(AppDestination.Downloads)
                } else if (existingIndex < outerBackStack.lastIndex) {
                    val removeCount = outerBackStack.lastIndex - existingIndex
                    repeat(removeCount) { outerBackStack.removeLastOrNull() }
                }
            }.launchIn(this)
        }
    }

    if (newTabUrlFlow != null && onExternalTabRequest != null) {
        LaunchedEffect(newTabUrlFlow, onExternalTabRequest) {
            newTabUrlFlow.collect { request ->
                outerNavActions.popToRoot()
                onExternalTabRequest(request)
            }
        }
    }

    NavDisplay(
        backStack = outerBackStack,
        onBack = { outerBackStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = { key: NavKey ->
            when (key) {
                AppDestination.Root -> navEntry(key) {
                    currentRootContent(outerNavActions)
                }

                AppDestination.Settings -> navEntry(key) {
                    SettingsNavContent(navActions = outerNavActions)
                }

                AppDestination.SiteSettingsList -> navEntry(key) {
                    SiteSettingsListNavContent(navActions = outerNavActions)
                }

                is AppDestination.SiteSettings -> navEntry(key) {
                    SiteSettingsNavContent(
                        key = key,
                        navActions = outerNavActions,
                        findTabSecurityInfo = findTabSecurityInfo,
                    )
                }

                is AppDestination.SiteFormInputPaths -> navEntry(key) {
                    SiteFormInputPathsNavContent(key = key, navActions = outerNavActions)
                }

                is AppDestination.SiteFormInputPath -> navEntry(key) {
                    SiteFormInputPathNavContent(key = key, navActions = outerNavActions)
                }

                is AppDestination.SiteFormInputField -> navEntry(key) {
                    SiteFormInputFieldNavContent(key = key, navActions = outerNavActions)
                }

                AppDestination.History -> navEntry(key) {
                    HistoryNavContent(
                        navActions = outerNavActions,
                        onNavigateToUrl = onNavigateToUrl,
                    )
                }

                AppDestination.Addresses -> navEntry(key) {
                    AddressesNavContent(navActions = outerNavActions)
                }

                AppDestination.CrashLogs -> navEntry(key) {
                    CrashLogsNavContent(navActions = outerNavActions)
                }

                AppDestination.WebApps -> navEntry(key) {
                    WebAppsNavContent(navActions = outerNavActions)
                }

                is AppDestination.CrashLogDetail -> navEntry(key) {
                    CrashLogDetailNavContent(key = key, navActions = outerNavActions)
                }

                is AppDestination.AddressEdit -> navEntry(key) {
                    AddressEditNavContent(key = key, navActions = outerNavActions)
                }

                AppDestination.Extensions -> navEntry(key) {
                    ExtensionsNavContent(navActions = outerNavActions)
                }

                is AppDestination.ExtensionSettings -> navEntry(key) {
                    ExtensionSettingsNavContent(
                        key = key,
                        navActions = outerNavActions,
                        onNavigateToUrl = onNavigateToUrl,
                    )
                }

                AppDestination.Downloads -> navEntry(key) {
                    DownloadsNavContent(
                        navActions = outerNavActions,
                        openRequest = pendingDownloadsOpenRequest,
                        onOpenDownloadsRequestConsumed = onOpenDownloadsRequestConsumed,
                        onNavigateToUrl = onNavigateToUrl,
                    )
                }

                is AppDestination.BackupProgress -> navEntry(key) {
                    BackupProgressNavContent(
                        key = key,
                        navActions = outerNavActions,
                    )
                }

                else -> error("Unknown destination: $key")
            }
        },
    )
}

@Stable
internal class OuterNavActions(private val backStack: MutableList<NavKey>) {
    fun add(destination: AppDestination) {
        backStack.add(destination)
    }

    fun addIfAbsent(destination: AppDestination) {
        if (backStack.none { it == destination }) backStack.add(destination)
    }

    fun pop() {
        backStack.removeLastOrNull()
    }

    fun popToRoot() {
        while (backStack.size > 1) {
            backStack.removeLastOrNull()
        }
    }

    /**
     * 現在のページのホストでサイト設定を開く。ホストを取り出せない URL（about: など）では何もしない。
     */
    fun openSiteSettings(currentUrl: String, tabId: String?) {
        val pageKey = parseFormInputPageKey(currentUrl)
        val host = extractSiteHost(currentUrl) ?: pageKey?.host ?: return
        add(
            AppDestination.SiteSettings(
                host = host,
                scheme = pageKey?.scheme ?: "https",
                port = pageKey?.port ?: 443,
                tabId = tabId,
            ),
        )
    }
}

/**
 * 外側シェル（履歴・ダウンロード）から内側ナビへタブ選択を依頼するための中継。
 *
 * 外側スタックに History / Downloads が積まれている間、Root の navEntry である
 * [MainBrowserContent] はコンポジションから外れる。コールバック参照を保持すると
 * 破棄済みコンポジションの `NavBackStack` を変更してしまい、Root 復帰時に
 * rememberSaveable のスナップショットから復元されて変更が失われる。
 * そのため要求を Channel にバッファし、Root 復帰後に生きている backStack へ適用する。
 */
@Stable
internal class SelectTabRequester {
    private val channel = Channel<String>(Channel.BUFFERED)

    val requests: Flow<String> = channel.receiveAsFlow()

    fun request(tabId: String) {
        channel.trySend(tabId)
    }
}

@Composable
private fun MainBrowserContent(
    uiState: BrowserAppUiState,
    eventHandler: ReceiveChannel<(BrowserViewModel.Event) -> Unit>,
    onRequestDownloadNotificationPermission: suspend () -> Unit,
    outerNavActions: OuterNavActions,
    selectTabRequester: SelectTabRequester,
) {
    val callbacks = uiState.callbacks

    /*
     * ナビゲーションはバックスタックが変わるまで画面の中身を使い回すため、
     * 直接キャプチャした値は画面を作った時点のまま更新されない
     */
    val currentUiState by rememberUpdatedState(uiState)

    val innerBackStack = rememberNavBackStack(BrowserNavDestination.Setup)
    val navController = remember(innerBackStack) { NavController(backStack = innerBackStack) }

    val selectTab: (String, BrowserNavDestination.Browser?) -> Unit = remember(navController, callbacks) {
        { tabId, beforeTab ->
            navController.selectTab(tabId, beforeTab)
            callbacks.onSelectTab(tabId)
        }
    }
    // 履歴・ダウンロードから開かれた URL のタブ選択要求を、Root 復帰後に消費する
    LaunchedEffect(selectTabRequester, selectTab) {
        selectTabRequester.requests.collect { tabId ->
            selectTab(tabId, null)
        }
    }

    val scope = rememberCoroutineScope()
    val tabsTransitionState = remember { TabsScreenTransitionState() }

    LaunchedEffect(eventHandler) {
        // 構成変更後は onTabsRestored が既に消費済み。NavBackStack が Setup に戻ったり
        // 別タブに復元されたりしても、ViewModel 上の選択タブへ戻す。
        val restoredSelectedTabId = callbacks.findRestoredSelectedTabId()
        if (restoredSelectedTabId != null) {
            navController.syncToSelectedTab(restoredSelectedTabId)
        }
        eventHandler.receiveAsFlow().collect { event ->
            event(object : BrowserViewModel.Event {
                override fun onTabsRestored(tabId: String) {
                    when {
                        innerBackStack.firstOrNull() is BrowserNavDestination.Setup -> {
                            selectTab(tabId, null)
                        }

                        else -> {
                            val currentBrowserTab = innerBackStack.filterIsInstance<BrowserNavDestination.Browser>().lastOrNull()
                            if (currentBrowserTab == null || !callbacks.isTabOpen(currentBrowserTab.tabId)) {
                                selectTab(tabId, null)
                            }
                        }
                    }
                }

                override fun onExternalDownloadTabClosed(targetTabId: String?) {
                    if (targetTabId != null) {
                        selectTab(targetTabId, null)
                    }
                }

                override fun selectTab(tabId: String) {
                    selectTab(tabId, null)
                }

                override fun replaceSelectedBrowserTab(tabId: String) {
                    navController.replaceCurrentBrowserTab(tabId)
                }
            })
        }
    }

    BackHandler(enabled = navController.isLastBackHandled) {
        navController.back()
    }

    NavDisplay(
        backStack = innerBackStack,
        onBack = { navController.back() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        transitionSpec = {
            val default = defaultTransitionSpec<NavKey>()(this)
            val initial = initialState.entries.lastOrNull() ?: return@NavDisplay default
            val target = targetState.entries.lastOrNull() ?: return@NavDisplay default
            tabsExpandTransition(tabsTransitionState)?.let { return@NavDisplay it }

            if (target.contentKey is BrowserNavDestination.Browser && initial.contentKey is BrowserNavDestination.Browser) {
                val targetBrowser = target.contentKey as BrowserNavDestination.Browser
                // 遷移元のタブから新しいタブを開いた場合のみ右にスライド。
                // beforeTab の存在だけで判定すると、連鎖的にタブを開いた後の
                // back() 時にも beforeTab が残っているためスライドが誤って再生される。
                if (targetBrowser.beforeTab == initial.contentKey) {
                    return@NavDisplay ContentTransform(
                        targetContentEnter = slideIn { IntOffset(it.width, 0) },
                        initialContentExit = slideOut { IntOffset(-it.width / 3, 0) },
                    )
                }
                // ジェスチャーでのタブ切替は BrowserScreen 側でアニメーションを処理するため、
                // NavDisplay 側では即座に切り替える
                return@NavDisplay ContentTransform(
                    initialContentExit = fadeOut(snap(100)),
                    targetContentEnter = fadeIn(snap(100)),
                )
            }

            if (target.contentKey is BrowserNavDestination.Tabs && initial.contentKey is BrowserNavDestination.Browser) {
                return@NavDisplay ContentTransform(
                    // タブ一覧は縮小させるページ画像が届くまで透明なため、その間は下のページを見せ続ける
                    initialContentExit = fadeOut(snap(delayMillis = TabsScreenTransitionDefaults.SHRINK_HOLD_MILLIS)),
                    targetContentEnter = EnterTransition.None,
                )
            }

            if (initial.contentKey is BrowserNavDestination.Browser) {
                return@NavDisplay ContentTransform(
                    initialContentExit = ExitTransition.None,
                    targetContentEnter = EnterTransition.None,
                )
            }

            default
        },
        popTransitionSpec = {
            tabsExpandTransition(tabsTransitionState) ?: popTransition { height -> -height }
        },
        predictivePopTransitionSpec = { popTransition { height -> -height / 2 } },
        entryProvider = { key: NavKey ->
            when (key) {
                is BrowserNavDestination.Setup -> navEntry(key) {
                }

                is BrowserNavDestination.Browser -> navEntry(key) {
                    val browserScreenViewModel: BrowserScreenViewModel = koinViewModel {
                        parametersOf(key.tabId)
                    }
                    val browserScreenUiState by browserScreenViewModel.uiState.collectAsState()
                    LaunchedEffect(browserScreenViewModel) {
                        browserScreenViewModel.eventHandler.receiveAsFlow().collect {
                            it(object : BrowserScreenViewModel.Event {
                                override fun selectTab(tabId: String) {
                                    selectTab(tabId, null)
                                }

                                override fun backToOpenerTab(tabId: String) {
                                    val targetTabId = callbacks.onCloseTabAndBackToOpener(tabId)
                                    if (targetTabId != null) {
                                        selectTab(targetTabId, null)
                                    }
                                }

                                override fun onExternalDownloadDialogResolved(tabId: String) {
                                    currentUiState.callbacks.onExternalDownloadDialogResolved(tabId)
                                }
                            })
                        }
                    }
                    val selectedTab = currentUiState.tabs[key.tabId]
                    LaunchedEffect(key.tabId, currentUiState.homepageUrl, selectedTab) {
                        if (selectedTab == null) {
                            // フォアグラウンド遷移直後にタブが見つからないケースのフレーキー解析用ログ。
                            // 該当時間帯に UrlBar が semantics tree から消えるテスト失敗との突き合わせに使う。
                            Log.d("SelectedBrowserTab", "selectedTab=null tabId=${key.tabId}")
                            callbacks.onTabMissing(key.tabId)
                        }
                    }
                    if (selectedTab == null) {
                        BrowserContentLoadingIndicator()
                    } else {
                        BrowserScreen(
                            tabId = key.tabId,
                            uiState = browserScreenUiState,
                            canGoBackInPage = selectedTab.browserTab.canGoBack,
                            previewHeaderContent = { modifier, preview, tabCount ->
                                BrowserToolbar(
                                    modifier = modifier,
                                    toolbarColor = preview.themeColor?.let { Color(it) },
                                    isFocused = false,
                                    onLongClickUrl = {},
                                    tabCount = tabCount,
                                    onOpenTabs = {},
                                    toolbarMenu = { _ -> },
                                    gestureState = null,
                                    updateVisibleMenu = {},
                                    canGoForward = false,
                                    onForward = {},
                                    canGoBack = false,
                                    onBack = {},
                                    onRefresh = {},
                                    onSuperRefresh = {},
                                    isPageLoading = false,
                                    onStopLoading = {},
                                    showTabButton = true,
                                    onTranslatePage = {},
                                    onLongPressHistory = {},
                                    urlInputState = UrlInputState(
                                        value = preview.currentUrl,
                                        onValueChange = {},
                                        onSubmit = {},
                                        onFocusChanged = {},
                                        enableSuggest = false,
                                        scrollEnabled = false,
                                    ),
                                )
                            },
                            browserTabContent = { modifier, tabCount, onToolbarHorizontalDrag, onToolbarDragEnd ->
                                GeckoBrowserTab(
                                    modifier = modifier,
                                    uiState = selectedTab,
                                    homepageUrl = currentUiState.homepageUrl,
                                    searchTemplate = currentUiState.searchTemplate,
                                    translationProvider = currentUiState.translationProvider,
                                    geminiNanoModelKey = currentUiState.geminiNanoModelKey,
                                    geminiNanoSemanticSearchModelKey = currentUiState.geminiNanoSemanticSearchModelKey,
                                    semanticSearchProvider = currentUiState.semanticSearchProvider,
                                    googleAiStudioApiKey = currentUiState.googleAiStudioApiKey,
                                    tabCount = tabCount,
                                    onInstallExtensionRequest = callbacks::onInstallExtensionFromPage,
                                    onRequestDownloadNotificationPermission = onRequestDownloadNotificationPermission,
                                    enableTabUi = true,
                                    showInstallExtensionItem = true,
                                    customTabMode = false,
                                    webAppMode = false,
                                    webAppPinnedHost = null,
                                    webAppLaunchInfo = null,
                                    toolbarVisible = true,
                                    systemBarsVisible = true,
                                    webAppRegisteredTitle = null,
                                    onWebAppCrossDomainNavigation = null,
                                    onCloseCustomTab = null,
                                    onOpenInBrowser = null,
                                    onOpenSettings = { outerNavActions.add(AppDestination.Settings) },
                                    onOpenDownloads = {
                                        outerNavActions.addIfAbsent(AppDestination.Downloads)
                                    },
                                    onOpenSiteSettings = { currentUrl ->
                                        outerNavActions.openSiteSettings(currentUrl, key.tabId)
                                    },
                                    onOpenTabs = { openingPage ->
                                        tabsTransitionState.open(openingPage)
                                        innerBackStack.add(BrowserNavDestination.Tabs)
                                    },
                                    profileSwitcher = currentUiState.profileSwitcher,
                                    onMoveTabToProfile = { tabId, url, profileId ->
                                        currentUiState.callbacks.onMoveTabToProfile(tabId, url, profileId)
                                    },
                                    onOpenNewSessionRequest = { uri ->
                                        val newTab = currentUiState.callbacks.onCreateTabForNewSession(
                                            url = uri,
                                            openerTabId = key.tabId,
                                        )
                                        WindowOpenSessionPolicy.scheduleSelectAfterCallback(
                                            selectTab = { selectTab(newTab.tabId, key) },
                                            retainOpeners = callbacks::onRetainOpenersOfLivePopups,
                                        )
                                        newTab.session
                                    },
                                    onOpenNewTabRequest = { uri, referrerUrl ->
                                        scope.launch {
                                            val newTabId = currentUiState.callbacks.onOpenTabFromOpener(
                                                url = uri,
                                                referrerUrl = referrerUrl,
                                                openerTabId = key.tabId,
                                            )
                                            selectTab(newTabId, key)
                                        }
                                    },
                                    onCloseTab = {
                                        val targetTabId = callbacks.onCloseTab(key.tabId)
                                        if (targetTabId != null) {
                                            selectTab(targetTabId, null)
                                        }
                                    },
                                    externalDownloadDialogListener = browserScreenUiState.externalDownloadDialogListener,
                                    externalTabInitialUrl = browserScreenUiState.externalTabInitialUrl,
                                    onHistoryRecord = browserScreenUiState.callbacks::onHistoryRecord,
                                    onHistoryTitleUpdate = browserScreenUiState.callbacks::onHistoryTitleUpdate,
                                    onRegisterWebApp = browserScreenUiState.callbacks::onRegisterWebApp,
                                    urlBarSuggestions = browserScreenUiState.urlBarSuggestions,
                                    onUrlInputChanged = browserScreenUiState.callbacks::onUrlInputChanged,
                                    onReevaluateOpenerRetention = {
                                        WindowOpenSessionPolicy.postAfterFrame {
                                            callbacks.onRetainOpenersOfLivePopups()
                                        }
                                    },
                                    onToolbarHorizontalDrag = onToolbarHorizontalDrag,
                                    onToolbarDragEnd = onToolbarDragEnd,
                                )
                            },
                        )
                    }
                }

                BrowserNavDestination.Tabs -> navEntry(key) {
                    val tabsViewModel: TabsScreenViewModel = koinViewModel()
                    val tabsUiState by tabsViewModel.uiState.collectAsState()
                    DisposableEffect(Unit) {
                        onDispose { navController.disposeTabs() }
                    }
                    val canExpandToSelectedPage by remember(navController, tabsTransitionState) {
                        derivedStateOf {
                            val selectedTabId = navController.getSelectedTab()
                            selectedTabId != null && tabsTransitionState.canExpandToPage(selectedTabId)
                        }
                    }
                    // カードをページへ拡大できない場合は引き取らず、NavDisplay の予測型バックによるスライドで閉じる
                    PredictiveBackHandler(
                        enabled = innerBackStack.lastOrNull() is BrowserNavDestination.Tabs && canExpandToSelectedPage,
                    ) { backEvents ->
                        val selectedTabId = navController.getSelectedTab()
                        if (selectedTabId == null) {
                            backEvents.collect {}
                        } else {
                            tabsTransitionState.followBackGesture(
                                tabId = selectedTabId,
                                progress = backEvents.map { it.progress },
                            )
                        }
                        navController.back()
                    }
                    LaunchedEffect(tabsViewModel) {
                        tabsViewModel.eventHandler.receiveAsFlow().collect {
                            it(object : TabsScreenViewModel.Event {
                                override fun onTabClosed(
                                    closedTabId: String,
                                    closedTabGroupId: TabGroupId?,
                                    nextSelectedTabId: String?,
                                ) {
                                    val wasCurrentBrowserTab = navController.getSelectedTab() == closedTabId
                                    // プロファイル削除では閉じたタブごとに同じ null が届くため、
                                    // 表示中のタブを閉じた場合だけ代替タブを作る
                                    if (nextSelectedTabId == null && wasCurrentBrowserTab) {
                                        scope.launch {
                                            val newTabId = currentUiState.callbacks.onCreateHomepageTab(
                                                insertAfterSelectedTab = true,
                                                profileId = null,
                                                groupId = closedTabGroupId,
                                            )
                                            selectTab(newTabId, null)
                                        }
                                    } else if (wasCurrentBrowserTab && nextSelectedTabId != null) {
                                        navController.replaceCurrentBrowserTab(nextSelectedTabId)
                                    }
                                }

                                override fun selectTab(tabId: String) {
                                    callbacks.onSelectTab(tabId)
                                    navController.replaceCurrentBrowserTab(tabId)
                                }

                                override fun openTab(tabId: String) {
                                    selectTab(tabId, null)
                                }

                                override fun openNewTab(currentGroupId: TabGroupId?, profileId: ProfileId) {
                                    scope.launch {
                                        val newTabId = currentUiState.callbacks.onCreateHomepageTab(
                                            insertAfterSelectedTab = false,
                                            profileId = profileId,
                                            groupId = currentGroupId,
                                        )
                                        selectTab(newTabId, null)
                                    }
                                }
                            })
                        }
                    }
                    TabsScreen(
                        uiState = tabsUiState,
                        profileSwitcher = currentUiState.tabsProfileSwitcher,
                        transitionState = tabsTransitionState,
                        closingToTabId = (innerBackStack.lastOrNull() as? BrowserNavDestination.Browser)?.tabId,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                else -> error("Unknown inner destination: $key")
            }
        },
    )
}

internal const val GITHUB_RELEASES_URL = "https://github.com/matsudamper/browsem/releases"

internal fun buildBackupFileName(): String {
    val formatter = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
    return "browsem-backup-${formatter.format(Date())}.${BackupRepository.FILE_EXTENSION}"
}

internal fun copyTextToClipboard(
    context: Context,
    label: String,
    text: String,
    message: String,
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

internal fun navEntry(
    key: NavKey,
    content: @Composable (NavKey) -> Unit,
): NavEntry<NavKey> {
    return NavEntry(
        key = key,
        contentKey = key,
        content = content,
    )
}

/**
 * タブ一覧からページへ切り替わるとき、タブ一覧がカードをページの大きさへ拡大できる場合の遷移。
 * 拡大し終えるまでタブ一覧を残し、ページは隠しておく。
 */
private fun <T : NavKey> AnimatedContentTransitionScope<Scene<T>>.tabsExpandTransition(
    tabsTransitionState: TabsScreenTransitionState,
): ContentTransform? {
    val initial = initialState.entries.lastOrNull() ?: return null
    val target = targetState.entries.lastOrNull()?.contentKey as? BrowserNavDestination.Browser ?: return null
    if (initial.contentKey !is BrowserNavDestination.Tabs) return null
    if (!tabsTransitionState.canExpandToPage(target.tabId)) return null
    return ContentTransform(
        initialContentExit = fadeOut(snap(delayMillis = TabsScreenTransitionDefaults.EXPAND_HOLD_MILLIS)),
        targetContentEnter = fadeIn(snap(delayMillis = TabsScreenTransitionDefaults.EXPAND_HOLD_MILLIS)),
    )
}

private fun <T : NavKey> AnimatedContentTransitionScope<Scene<T>>.popTransition(
    heightProvider: (Int) -> Int,
): ContentTransform {
    val default = defaultPopTransitionSpec<T>()(this)
    val initial = initialState.entries.lastOrNull() ?: return default
    val target = targetState.entries.lastOrNull() ?: return default

    if (initial.contentKey is BrowserNavDestination.Tabs && target.contentKey is BrowserNavDestination.Browser) {
        return ContentTransform(
            initialContentExit = slideOut {
                IntOffset(x = 0, y = heightProvider(it.height))
            },
            targetContentEnter = EnterTransition.None,
        )
    }

    if (target.contentKey is BrowserNavDestination.Browser) {
        return ContentTransform(
            initialContentExit = ExitTransition.None,
            targetContentEnter = EnterTransition.None,
        )
    }

    return default
}
