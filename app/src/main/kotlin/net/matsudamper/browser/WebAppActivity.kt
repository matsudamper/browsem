package net.matsudamper.browser

import android.Manifest
import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import net.matsudamper.browser.feature.webapk.InstalledWebApk
import net.matsudamper.browser.screen.browser.WebAppScreenViewModel
import net.matsudamper.browser.ui.browser.BrowserContentLoadingIndicator
import net.matsudamper.browser.ui.common.BrowserTheme
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import org.mozilla.geckoview.GeckoRuntime

/**
 * ホームに「アプリとして追加」された場合に起動するActivity。
 * カスタムタブに近い外観だが、閉じるボタンはなく、バックボタンでブラウザ履歴を遡る。
 * 独立したタスクとして管理され、アプリの履歴（最近使ったアプリ）に残る。
 */
open class WebAppActivity : ComponentActivity() {
    private val geckoRuntimeInitializer: GeckoRuntimeInitializer by inject()

    /** まだ開いていないリンク。開く前に Activity が作り直されても失わないよう保存する */
    private val pendingLinkUrl = MutableStateFlow<String?>(null)
    private val isToolbarRequested = MutableStateFlow(false)
    private var geckoRuntime: GeckoRuntime? by mutableStateOf(null)
    private var pendingDownloadNotificationPermissionDeferred: CompletableDeferred<Unit>? = null

    private val requestDownloadNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        pendingDownloadNotificationPermissionDeferred?.complete(Unit)
        pendingDownloadNotificationPermissionDeferred = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingLinkUrl.value = savedInstanceState?.getString(STATE_PENDING_LINK_URL)
        isToolbarRequested.value = savedInstanceState?.getBoolean(STATE_TOOLBAR_REQUESTED) == true
        // GeckoRuntime の生成は設定値の読み出しを伴うため、メインスレッドをブロックせずに待つ。
        lifecycleScope.launch {
            val initialized = geckoRuntimeInitializer.initialize()
            if (isFinishing || isDestroyed) return@launch
            initialized.settings.setExtensionsWebAPIEnabled(true)
            geckoRuntime = initialized
        }

        // savedInstanceState があるのは、プロセス終了後に Recents から Activity が再生成されたとき。
        // このときだけ前回のページ状態を復元し、アイコンから新しく起動したときは起動ページから開く。
        val target = if (intent.action == Intent.ACTION_VIEW) WebAppLaunchUri.parse(intent.data) else null
        val webApk = if (target is WebAppLaunchTarget.Registered) findInstalledWebApk(target) else null
        val display = webApk?.display
        if (display != null) {
            requestedOrientation = display.requestedOrientation()
        }
        val launchRequest = WebAppLaunchRequest(
            target = target,
            restoresSession = savedInstanceState != null,
            webApk = webApk,
        )
        setContent {
            // ViewModel は GeckoRuntime を必要とするため、初期化を待ってから触る。
            if (geckoRuntime == null) return@setContent
            val browserViewModel: WebAppBrowserViewModel = koinViewModel { parametersOf(launchRequest) }
            val currentUiState by browserViewModel.uiState.collectAsState()
            val uiState = currentUiState ?: return@setContent
            val callbacks = uiState.callbacks
            LaunchedEffect(browserViewModel) {
                browserViewModel.eventHandler.receiveAsFlow().collect { handler ->
                    handler(object : WebAppBrowserViewModel.Event {
                        override fun startCustomTabForWindowOpen(handoffToken: String) {
                            this@WebAppActivity.startCustomTabForWindowOpen(handoffToken)
                        }

                        override fun relaunch(launchInfo: WebAppLaunchInfo) {
                            startActivity(WebAppLaunchUri.createIntent(this@WebAppActivity, launchInfo))
                            finishAndRemoveTask()
                        }
                    })
                }
            }

            LaunchedEffect(browserViewModel) {
                pendingLinkUrl.filterNotNull().collect { url ->
                    pendingLinkUrl.value = null
                    callbacks.onOpenLink(url)
                }
            }

            LaunchedEffect(browserViewModel) {
                isToolbarRequested.filter { it }.collect {
                    isToolbarRequested.value = false
                    callbacks.onShowToolbar()
                }
            }

            BrowserTheme(themeMode = uiState.settings.themeMode) {
                val webAppScreenViewModel: WebAppScreenViewModel = koinViewModel()
                val screenUiState by webAppScreenViewModel.uiState.collectAsState()

                BrowserAppShell(
                    findTabSecurityInfo = callbacks::findTabSecurityInfo,
                ) { outerNavActions ->
                    val webAppTab = uiState.tab
                    if (webAppTab == null) {
                        BrowserContentLoadingIndicator()
                    } else {
                        val activeTab = webAppTab.tab.browserTab
                        val taskTitle = activeTab.title
                        val taskFavicon = activeTab.faviconBitmap
                        LaunchedEffect(taskTitle, taskFavicon) {
                            updateTaskDescription(taskTitle, taskFavicon)
                        }
                        val settings = uiState.settings
                        GeckoBrowserTab(
                            modifier = Modifier.fillMaxSize(),
                            uiState = webAppTab.tab,
                            homepageUrl = webAppTab.startUrl,
                            searchTemplate = settings.searchTemplate,
                            translationProvider = settings.translationProvider,
                            geminiNanoModelKey = settings.geminiNanoModelKey,
                            geminiNanoSemanticSearchModelKey = settings.geminiNanoSemanticSearchModelKey,
                            semanticSearchProvider = settings.semanticSearchProvider,
                            googleAiStudioApiKey = settings.googleAiStudioApiKey,
                            tabCount = 1,
                            onInstallExtensionRequest = {},
                            onRequestDownloadNotificationPermission = { requestDownloadNotificationPermission() },
                            onOpenSettings = {},
                            onOpenSiteSettings = { url ->
                                outerNavActions.openSiteSettings(url, activeTab.tabId)
                            },
                            onOpenDownloads = null,
                            onOpenTabs = {},
                            enableTabUi = false,
                            showInstallExtensionItem = false,
                            customTabMode = false,
                            webAppMode = true,
                            webAppPinnedHost = webAppTab.pinnedHost,
                            webAppLaunchInfo = webAppTab.launchInfo,
                            toolbarVisible = webAppTab.toolbarVisible,
                            systemBarsVisible = webAppTab.systemBarsVisible,
                            webAppRegisteredTitle = webAppTab.registeredTitle,
                            onWebAppCrossDomainNavigation = ::openInCustomTab,
                            onCloseCustomTab = null,
                            onOpenInBrowser = ::openInMainBrowser,
                            onOpenNewSessionRequest = { uri ->
                                callbacks.onOpenPopup(uri, activeTab.tabId)
                            },
                            onOpenNewTabRequest = { uri, referrerUrl ->
                                openNewTabInMainBrowser(uri, referrerUrl)
                            },
                            onCloseTab = null,
                            externalDownloadDialogListener = null,
                            externalTabInitialUrl = null,
                            onToolbarHorizontalDrag = {},
                            onToolbarDragEnd = {},
                            onHistoryRecord = screenUiState.callbacks::onHistoryRecord,
                            onHistoryTitleUpdate = screenUiState.callbacks::onHistoryTitleUpdate,
                            onRegisterWebApp = screenUiState.callbacks::onRegisterWebApp,
                            urlBarSuggestions = screenUiState.urlBarSuggestions,
                            onUrlInputChanged = screenUiState.callbacks::onUrlInputChanged,
                            onReevaluateOpenerRetention = {
                                WindowOpenSessionPolicy.postAfterFrame {
                                    callbacks.onRetainOpenersOfLivePopups()
                                }
                            },
                            profileSwitcher = null,
                            onMoveTabToProfile = null,
                        )
                    }
                }
            }
        }
    }

    /** 表示中のアプリでリンクを開く。アプリと別のホストの URL は無視する */
    protected fun openLink(url: String) {
        pendingLinkUrl.value = url
    }

    /** アドレスバーを隠すアプリで、閉じるまでアドレスバーを表示する */
    protected fun showToolbar() {
        isToolbarRequested.value = true
    }

    /** @return APK から起動した画面でなければ null */
    internal open fun findInstalledWebApk(target: WebAppLaunchTarget.Registered): InstalledWebApk? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PENDING_LINK_URL, pendingLinkUrl.value)
        outState.putBoolean(STATE_TOOLBAR_REQUESTED, isToolbarRequested.value)
    }

    private fun openNewTabInMainBrowser(url: String, referrerUrl: String?) {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                referrerUrl?.let { putExtra(CustomTabActivity.EXTRA_NEW_TAB_REFERRER_URL, it) }
            },
        )
    }

    override fun onDestroy() {
        pendingDownloadNotificationPermissionDeferred?.cancel(
            CancellationException("Activity was destroyed before download notification permission completed."),
        )
        pendingDownloadNotificationPermissionDeferred = null
        super.onDestroy()
    }

    private fun openInCustomTab(url: String) {
        CustomTabsIntent.Builder()
            .build()
            .apply { intent.setPackage(packageName) }
            .launchUrl(this, Uri.parse(url))
    }

    /**
     * 現在のURLを通常ブラウザで開く。
     * ウェブアプリ側は閉じずにそのまま維持する。
     */
    private fun openInMainBrowser(url: String) {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
            },
        )
    }

    /**
     * Recents に表示するタイトルとアイコンを更新する。
     * favicon が無い場合はアイコン未指定とし、ランチャー側のデフォルトに任せる。
     *
     * 公開 API の TaskDescription.Builder.setIcon は drawable resource id のみ受け付け、
     * Bitmap を渡すには deprecated コンストラクタを使う必要があるため、ここでは
     * Bitmap を直接渡す旧コンストラクタを使用する。
     */
    @Suppress("DEPRECATION")
    private fun updateTaskDescription(title: String, favicon: Bitmap?) {
        val label = title.takeIf { it.isNotBlank() }
        val description = ActivityManager.TaskDescription(label, favicon)
        setTaskDescription(description)
    }

    /**
     * ダウンロード通知を表示するために POST_NOTIFICATIONS パーミッションを要求し、
     * ユーザーが GRANT または DENY を選択するまで待機する。
     */
    private suspend fun requestDownloadNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        // 別のダウンロード通知パーミッション要求が保留中の場合は合流して待機
        val existingDownloadDeferred = pendingDownloadNotificationPermissionDeferred
        if (existingDownloadDeferred != null) {
            existingDownloadDeferred.await()
            return
        }
        val deferred = CompletableDeferred<Unit>()
        pendingDownloadNotificationPermissionDeferred = deferred
        requestDownloadNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        deferred.await()
    }

    private companion object {
        private const val STATE_PENDING_LINK_URL = "pending_link_url"
        private const val STATE_TOOLBAR_REQUESTED = "toolbar_requested"
    }
}
