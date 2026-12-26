package net.matsudamper.browser

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.browser.customtabs.CustomTabsSessionToken
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import net.matsudamper.browser.data.ThemeMode
import net.matsudamper.browser.feature.media.MediaWebExtension
import net.matsudamper.browser.feature.themecolor.ThemeColorWebExtension
import net.matsudamper.browser.ui.common.BrowserTheme
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf
import org.mozilla.geckoview.GeckoRuntime

class CustomTabActivity : ComponentActivity() {
    private val geckoRuntimeInitializer: GeckoRuntimeInitializer by inject()
    private var geckoRuntime: GeckoRuntime? by mutableStateOf(null)

    // ViewModel は GeckoRuntime を必要とするため、初期化を待ってから触る。
    private val browserViewModel: CustomTabBrowserViewModel by viewModel {
        parametersOf(
            CustomTabLaunchRequest(
                initialUrl = ExternalInitialUrlPolicy.sanitize(intent.dataString).orEmpty(),
                customTabsSessionToken = CustomTabsSessionToken.getSessionTokenFromIntent(intent),
                handoffToken = intent.getStringExtra(WindowOpenHandoffStore.EXTRA_HANDOFF_TOKEN),
            ),
        )
    }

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
        // キーボード直上に未描画領域が生じても下層 Activity（WebApp 等）が透けないよう、
        // ウィンドウ背景を不透明にしておく。
        window.setBackgroundDrawable(ColorDrawable(Color.BLACK))

        // GeckoRuntime の生成は設定値の読み出しを伴うため、メインスレッドをブロックせずに待つ。
        lifecycleScope.launch {
            val initialized = geckoRuntimeInitializer.initialize()
            if (isFinishing || isDestroyed) return@launch
            initialized.settings.setExtensionsWebAPIEnabled(true)
            geckoRuntime = initialized
            browserViewModel.eventHandler.receiveAsFlow().collect { handler ->
                handler(object : CustomTabBrowserViewModel.Event {
                    override fun closeScreen() {
                        finish()
                    }

                    override fun startCustomTabForWindowOpen(handoffToken: String) {
                        this@CustomTabActivity.startCustomTabForWindowOpen(handoffToken)
                    }
                })
            }
        }
        setContent {
            val runtime = geckoRuntime ?: return@setContent
            val currentUiState by browserViewModel.uiState.collectAsState()
            val uiState = currentUiState ?: return@setContent

            BrowserTheme(themeMode = uiState.settings.themeMode) {
                WebAuthnCompatStartupGate(runtime = runtime) {
                    BrowserAppShell(
                        findTabSecurityInfo = uiState.callbacks::findTabSecurityInfo,
                    ) { outerNavActions ->
                        CustomTabOpaqueShell {
                            CustomTabScreen(
                                uiState = uiState,
                                outerNavActions = outerNavActions,
                                onClose = ::finish,
                                onOpenInBrowser = ::openInMainBrowser,
                                onOpenNewTabInBrowser = ::openNewTabInMainBrowser,
                                onRequestDownloadNotificationPermission = {
                                    requestDownloadNotificationPermission()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        pendingDownloadNotificationPermissionDeferred?.cancel(
            CancellationException("Activity was destroyed before download notification permission completed."),
        )
        pendingDownloadNotificationPermissionDeferred = null
        super.onDestroy()
    }

    @VisibleForTesting
    internal fun browserTabControllerForTesting(): BrowserTabController {
        return browserViewModel.browserTabControllerForTesting()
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

    /**
     * カスタムタブの内容を通常ブラウザへ引き継いで開く。
     *
     * @param handoffToken [CustomTabHandoffStore] へ預けたセッションを取り出すためのトークン
     */
    private fun openInMainBrowser(url: String, handoffToken: String) {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                putExtra(CustomTabHandoffStore.EXTRA_HANDOFF_TOKEN, handoffToken)
            },
        )
        finish()
    }

    private fun openNewTabInMainBrowser(url: String, referrerUrl: String?) {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(url)
                referrerUrl?.let { putExtra(EXTRA_NEW_TAB_REFERRER_URL, it) }
            },
        )
    }

    companion object {
        internal const val EXTRA_NEW_TAB_REFERRER_URL = "extra_new_tab_referrer_url"
    }
}

@Composable
private fun CustomTabScreen(
    uiState: CustomTabUiState,
    outerNavActions: OuterNavActions,
    onClose: () -> Unit,
    onOpenInBrowser: (url: String, handoffToken: String) -> Unit,
    onOpenNewTabInBrowser: (url: String, referrerUrl: String?) -> Unit,
    onRequestDownloadNotificationPermission: suspend () -> Unit,
) {
    val themeColorExtension: ThemeColorWebExtension = koinInject()
    val mediaWebExtension: MediaWebExtension = koinInject()
    val callbacks = uiState.callbacks
    LaunchedEffect(callbacks) {
        callbacks.onCreateInitialTab()
    }
    val activeTab = uiState.tab
    if (activeTab == null) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }
    val activeTabId = activeTab.browserTab.tabId

    // 「ブラウザで開く」は GeckoSession をそのまま引き渡す。引き渡す前に GeckoBrowserTab を
    // composition から外して、この画面が張った delegate と拡張機能のセッション登録を解いておく。
    // 解く前に渡すと、引き渡し先が張り直した登録を、この画面の破棄が後から解除してしまう。
    var requestedOpenInBrowserUrl by remember { mutableStateOf<String?>(null) }
    val currentOnOpenInBrowser by rememberUpdatedState(onOpenInBrowser)
    val openInBrowserUrl = requestedOpenInBrowserUrl
    if (openInBrowserUrl != null) {
        LaunchedEffect(openInBrowserUrl) {
            val handoffToken = callbacks.onHandOffTabToMainBrowser(activeTabId)
            if (handoffToken != null) {
                currentOnOpenInBrowser(openInBrowserUrl, handoffToken)
            }
        }
        return
    }

    val settings = uiState.settings
    GeckoBrowserTab(
        modifier = Modifier.fillMaxSize(),
        uiState = activeTab,
        homepageUrl = settings.homepageUrl,
        searchTemplate = settings.searchTemplate,
        translationProvider = settings.translationProvider,
        geminiNanoModelKey = settings.geminiNanoModelKey,
        geminiNanoSemanticSearchModelKey = settings.geminiNanoSemanticSearchModelKey,
        semanticSearchProvider = settings.semanticSearchProvider,
        googleAiStudioApiKey = settings.googleAiStudioApiKey,
        themeColorExtension = themeColorExtension,
        mediaWebExtension = mediaWebExtension,
        tabCount = 1,
        onInstallExtensionRequest = {},
        onRequestDownloadNotificationPermission = onRequestDownloadNotificationPermission,
        onOpenSettings = {},
        onOpenSiteSettings = { url ->
            outerNavActions.openSiteSettings(url, activeTabId)
        },
        onOpenDownloads = null,
        onOpenTabs = {},
        enableTabUi = false,
        showInstallExtensionItem = false,
        customTabMode = true,
        webAppMode = false,
        webAppPinnedHost = null,
        webAppLaunchInfo = null,
        webAppRegisteredTitle = null,
        onWebAppCrossDomainNavigation = null,
        onCloseCustomTab = onClose,
        onOpenInBrowser = { url -> requestedOpenInBrowserUrl = url },
        onOpenNewSessionRequest = { uri ->
            callbacks.onOpenPopup(uri, activeTabId)
        },
        onOpenNewTabRequest = { uri, referrerUrl ->
            onOpenNewTabInBrowser(uri, referrerUrl)
        },
        onCloseTab = onClose,
        externalDownloadDialogListener = null,
        externalTabInitialUrl = null,
        onToolbarHorizontalDrag = {},
        onToolbarDragEnd = {},
        onHistoryRecord = uiState.browserScreenCallbacks::onHistoryRecord,
        onHistoryTitleUpdate = uiState.browserScreenCallbacks::onHistoryTitleUpdate,
        onRegisterWebApp = uiState.browserScreenCallbacks::onRegisterWebApp,
        urlBarSuggestions = uiState.urlBarSuggestions,
        onUrlInputChanged = uiState.browserScreenCallbacks::onUrlInputChanged,
        onReevaluateOpenerRetention = {
            WindowOpenSessionPolicy.postAfterFrame {
                callbacks.onRetainOpenersOfLivePopups()
            }
        },
        profileSwitcher = uiState.profileSwitcher,
        onMoveTabToProfile = callbacks::onMoveTabToProfile,
    )
}

@Composable
internal fun CustomTabOpaqueShell(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .semantics {
                testTagsAsResourceId = true
            },
    ) {
        content()
    }
}

@Preview(name = "CustomTabOpaqueShellLight", widthDp = 412, heightDp = 915)
@Preview(
    name = "CustomTabOpaqueShellDark",
    widthDp = 412,
    heightDp = 915,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PreviewCustomTabOpaqueShell() {
    BrowserTheme(themeMode = ThemeMode.THEME_SYSTEM) {
        CustomTabOpaqueShell {
            CustomTabToolbar(
                title = "example.com",
                url = "https://example.com/page",
                onClose = {},
                toolbarColor = null,
                onRefresh = {},
                onSuperRefresh = {},
                onHome = {},
                onForward = {},
                canGoForward = false,
                onBack = {},
                canGoBack = true,
                onLongPressHistory = {},
                isPcMode = false,
                onPcModeToggle = {},
                showInstallExtensionItem = false,
                onInstallExtension = {},
                onTranslatePage = {},
                onShare = {},
                onFindInPage = {},
                onSemanticFindInPage = {},
                onAddToHomeScreen = {},
                showAddToHomeScreen = true,
                onOpenInBrowser = {},
                onOpenSiteSettings = {},
                pageZoomPercent = 100,
                onPageZoomIn = {},
                onPageZoomOut = {},
                onResetPageZoom = {},
                profileSwitcher = null,
                currentTabProfileId = null,
                onMoveTabToProfile = null,
            )
        }
    }
}
