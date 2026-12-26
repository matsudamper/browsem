package net.matsudamper.browser

import android.Manifest
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.RequiresApi
import androidx.browser.customtabs.CustomTabsSessionToken
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime

class MainActivity : ComponentActivity() {

    private val startupViewModel: MainStartupViewModel by viewModel()

    // GeckoRuntime を必要とするため、startupViewModel が準備を終えてから触る。
    private val browserViewModel: BrowserViewModel by viewModel()
    private val pendingNewTabRequests: PendingNewTabRequestsViewModel by viewModels()
    private var pendingActivityResult: GeckoResult<Intent>? = null
    private var activityDelegateAttached = false
    private val consumedOpenDownloadsRequestIds: MutableSet<String> = mutableSetOf()
    private val openDownloadsChannel = Channel<OpenDownloadsRequest>(Channel.CONFLATED)

    // リコンポーズのたびに新しい Flow が生成されチャネルがキャンセルされるのを防ぐため、
    // Composable の外でプロパティとして保持する
    private val openDownloadsFlow = openDownloadsChannel.receiveAsFlow()

    private var pendingDownloadNotificationPermissionDeferred: CompletableDeferred<Unit>? = null
    private var hostsBrowserContent = false
    private var systemNavigationObserverCallback: Any? = null

    private val requestDownloadNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ ->
        pendingDownloadNotificationPermissionDeferred?.complete(Unit)
        pendingDownloadNotificationPermissionDeferred = null
    }

    private val geckoActivityLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pendingResult = pendingActivityResult ?: return@registerForActivityResult
        pendingActivityResult = null

        if (result.resultCode == RESULT_OK) {
            pendingResult.complete(result.data ?: Intent())
        } else {
            pendingResult.completeExceptionally(
                CancellationException("Gecko activity cancelled. resultCode=${result.resultCode}"),
            )
        }
    }

    private val activityDelegate = GeckoRuntime.ActivityDelegate { pendingIntent ->
        if (pendingActivityResult != null) {
            return@ActivityDelegate GeckoResult.fromException(
                IllegalStateException("Another Gecko activity request is already pending."),
            )
        }

        val result = GeckoResult<Intent>()
        pendingActivityResult = result

        try {
            geckoActivityLauncher.launch(IntentSenderRequest.Builder(pendingIntent).build())
        } catch (e: IntentSender.SendIntentException) {
            pendingActivityResult = null
            result.completeExceptionally(e)
        }

        result
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        savedInstanceState?.getStringArray(KEY_OPEN_DOWNLOADS_CONSUMED_REQUEST_IDS)?.let { requestIds ->
            consumedOpenDownloadsRequestIds.addAll(requestIds)
        }
        if (intent.isCustomTabLaunchIntent()) {
            launchCustomTabActivity(intent)
            finish()
            return
        }
        hostsBrowserContent = true
        registerSystemNavigationObserverIfAvailable()

        lifecycleScope.launch {
            startupViewModel.uiState.first { it.browserVisible }
            if (isFinishing || isDestroyed) return@launch
            val callbacks = browserViewModel.uiState.filterNotNull().first().callbacks
            if (isFinishing || isDestroyed) return@launch
            callbacks.onAttachActivityDelegate(activityDelegate)
            activityDelegateAttached = true
        }

        // GeckoRuntime に依存しない Intent 処理を先に実行する。
        // チャネルはバッファ付きなので BrowserApp の composition 開始後に消費される。
        val openDownloadsIntentRequestId = openDownloadsRequestIdFrom(intent)
        when {
            OpenDownloadsIntentPolicy.shouldClearRestoredIntent(
                intent.action,
                openDownloadsIntentRequestId,
                consumedOpenDownloadsRequestIds,
            ) -> {
                consumeOpenDownloadsIntent(intent)
            }

            OpenDownloadsIntentPolicy.shouldDispatch(
                intent.action,
                openDownloadsIntentRequestId,
                consumedOpenDownloadsRequestIds,
            ) -> {
                dispatchOpenDownloadsIntent(intent)
            }
        }
        if (intent.action != DownloadWorker.ACTION_OPEN_DOWNLOADS &&
            LaunchIntentDeepLinkPolicy.shouldDispatch(
                isActivityRecreated = savedInstanceState != null,
                intentFlags = intent.flags,
            )
        ) {
            dispatchDeepLinkIntent(intent)
        }

        // GeckoRuntime の初期化より先に UI を描画し、スプラッシュ画面でのフリーズを防ぐ。
        setContent {
            val startupUiState by startupViewModel.uiState.collectAsState()
            Box(
                modifier = Modifier.semantics {
                    testTagsAsResourceId = true
                },
            ) {
                if (startupUiState.browserVisible) {
                    val browserUiState by browserViewModel.uiState.collectAsState()
                    BrowserApp(
                        uiState = browserUiState,
                        eventHandler = browserViewModel.eventHandler,
                        newTabUrlFlow = pendingNewTabRequests.requests,
                        openDownloadsFlow = openDownloadsFlow,
                        onOpenDownloadsRequestConsumed = ::markOpenDownloadsIntentConsumed,
                        onRequestDownloadNotificationPermission = {
                            requestDownloadNotificationPermission()
                        },
                    )
                    val currentBrowserUiState = browserUiState
                    if (currentBrowserUiState != null) {
                        ExtensionInstallDialogs(
                            uiState = currentBrowserUiState.extensionInstall,
                            callbacks = currentBrowserUiState.callbacks,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }

        // 最初のフレーム描画後に GeckoRuntime を初期化する。
        // これによりスプラッシュが解除されてからブロッキングの可能性がある処理が走る。
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                startupViewModel.uiState.value.callbacks.onFirstFrameDrawn()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.isCustomTabLaunchIntent()) {
            launchCustomTabActivity(intent, finishCurrentTask = true)
            return
        }
        if (intent.action == DownloadWorker.ACTION_OPEN_DOWNLOADS) {
            setIntent(intent)
            dispatchOpenDownloadsIntent(intent)
            return
        }
        dispatchDeepLinkIntent(intent)
    }

    /** VIEW Intent の URL を新規タブ要求として流す */
    private fun dispatchDeepLinkIntent(intent: Intent) {
        val url = ExternalInitialUrlPolicy.sanitize(intent.dataString) ?: return
        val result = pendingNewTabRequests.enqueue(
            NewTabRequest(
                url = url,
                customTabHandoffToken = intent.getStringExtra(CustomTabHandoffStore.EXTRA_HANDOFF_TOKEN),
                referrerUrl = intent.getStringExtra(CustomTabActivity.EXTRA_NEW_TAB_REFERRER_URL),
            ),
        )
        if (result.isFailure) {
            Log.e("MainActivity", "URL の送信に失敗: $url, reason=${result.exceptionOrNull()}")
        }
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
        pendingDownloadNotificationPermissionDeferred?.let {
            it.await()
            return
        }
        val deferred = CompletableDeferred<Unit>()
        pendingDownloadNotificationPermissionDeferred = deferred
        requestDownloadNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        deferred.await()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (consumedOpenDownloadsRequestIds.isNotEmpty()) {
            outState.putStringArray(
                KEY_OPEN_DOWNLOADS_CONSUMED_REQUEST_IDS,
                consumedOpenDownloadsRequestIds.toTypedArray(),
            )
        }
    }

    private fun dispatchOpenDownloadsIntent(intent: Intent) {
        val requestId = openDownloadsRequestIdFrom(intent)
        // 同じ通知の再タップでは onNewIntent から再配信する。消費済み集合に残っていると
        // プロセス復元時に shouldClearRestoredIntent で誤ってクリアされる。
        consumedOpenDownloadsRequestIds.remove(requestId)
        openDownloadsChannel.trySend(
            OpenDownloadsRequest(
                workerId = intent.getStringExtra(DownloadWorker.EXTRA_WORKER_ID),
                requestId = requestId,
            ),
        )
    }

    /** UI がダウンロード画面への遷移とハイライト要求を処理した後に Intent を消費する。 */
    internal fun markOpenDownloadsIntentConsumed(requestId: String) {
        if (intent.action != DownloadWorker.ACTION_OPEN_DOWNLOADS) return
        if (openDownloadsRequestIdFrom(intent) != requestId) return
        consumedOpenDownloadsRequestIds.add(requestId)
        consumeOpenDownloadsIntent(intent)
    }

    /**
     * 起動 Intent を使い回し、ダウンロード通知用の action / extra だけ消費する。
     */
    private fun consumeOpenDownloadsIntent(intent: Intent) {
        intent.removeExtra(DownloadWorker.EXTRA_WORKER_ID)
        intent.removeExtra(DownloadWorker.EXTRA_OPEN_DOWNLOADS_REQUEST_ID)
        intent.action = null
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (startupViewModel.uiState.value.browserVisible) {
            browserViewModel.uiState.value?.callbacks?.onScreenResumed()
        }
    }

    override fun onDestroy() {
        unregisterSystemNavigationObserverIfNeeded()
        val browserCallbacks = if (startupViewModel.uiState.value.browserVisible) {
            browserViewModel.uiState.value?.callbacks
        } else {
            null
        }
        if (hostsBrowserContent && isFinishing) {
            browserCallbacks?.onScreenFinishing()
        }
        pendingActivityResult?.completeExceptionally(
            CancellationException("Activity was destroyed before Gecko activity completed."),
        )
        pendingActivityResult = null
        pendingDownloadNotificationPermissionDeferred?.cancel(
            CancellationException("Activity was destroyed before download notification permission completed."),
        )
        pendingDownloadNotificationPermissionDeferred = null
        if (activityDelegateAttached) {
            browserCallbacks?.onDetachActivityDelegate(activityDelegate)
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_CUSTOM_TABS_SESSION = "android.support.customtabs.extra.SESSION"
        private const val EXTRA_CUSTOM_TABS_SESSION_ID = "androidx.browser.customtabs.extra.SESSION_ID"

        private const val KEY_OPEN_DOWNLOADS_CONSUMED_REQUEST_IDS = "open_downloads_consumed_request_ids"
    }

    private fun Intent.isCustomTabLaunchIntent(): Boolean {
        if (action != Intent.ACTION_VIEW) return false
        if (CustomTabsSessionToken.getSessionTokenFromIntent(this) != null) {
            return true
        }
        val extras = extras ?: return false
        return extras.containsKey(EXTRA_CUSTOM_TABS_SESSION) ||
            extras.containsKey(EXTRA_CUSTOM_TABS_SESSION_ID)
    }

    private fun launchCustomTabActivity(
        sourceIntent: Intent,
        finishCurrentTask: Boolean = false,
    ) {
        val customTabIntent = Intent(this, CustomTabActivity::class.java).apply {
            action = sourceIntent.action
            data = sourceIntent.data
            sourceIntent.extras?.let { putExtras(it) }
        }
        startActivity(customTabIntent)
        if (finishCurrentTask) {
            finishAndRemoveTask()
        }
    }

    private fun registerSystemNavigationObserverIfAvailable() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return
        }
        registerSystemNavigationObserverApi36()
    }

    private fun unregisterSystemNavigationObserverIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) {
            return
        }
        unregisterSystemNavigationObserverApi36()
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun registerSystemNavigationObserverApi36() {
        if (systemNavigationObserverCallback != null) {
            return
        }
        val callback = OnBackInvokedCallback {
            lifecycleScope.launch {
                runCatching {
                    if (startupViewModel.uiState.value.browserVisible) {
                        browserViewModel.uiState.value?.callbacks?.onCleanupSelectedExternalTabOnActivityFinish()
                    }
                }.onFailure { error ->
                    Log.e("MainActivity", "外部タブのバッククリーンアップに失敗", error)
                }
            }
        }
        runCatching {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_SYSTEM_NAVIGATION_OBSERVER,
                callback,
            )
            systemNavigationObserverCallback = callback
        }.onFailure { error ->
            Log.w(
                "MainActivity",
                "システムナビゲーション observer の登録に失敗。終了時クリーンアップへフォールバック",
                error,
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun unregisterSystemNavigationObserverApi36() {
        val callback = systemNavigationObserverCallback as? OnBackInvokedCallback ?: return
        runCatching {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(callback)
        }
        systemNavigationObserverCallback = null
    }
}

@Composable
private fun ExtensionInstallDialogs(
    uiState: BrowserAppUiState.ExtensionInstallUiState,
    callbacks: BrowserAppUiState.Callbacks,
) {
    val installPrompt = uiState.installPrompt
    if (installPrompt != null) {
        InstallPromptDialog(
            prompt = installPrompt,
            resolveInstallPrompt = callbacks::onResolveExtensionInstallPrompt,
        )
    }
    val permissionPrompt = uiState.permissionPrompt
    if (permissionPrompt != null) {
        PermissionPromptDialog(
            prompt = permissionPrompt,
            resolvePermissionPrompt = callbacks::onResolveExtensionPermissionPrompt,
        )
    }
    val failureMessage = uiState.failureMessage
    if (failureMessage != null) {
        InstallFailureDialog(
            message = failureMessage,
            onDismiss = callbacks::onDismissExtensionInstallFailure,
        )
    }
}

@Composable
private fun InstallPromptDialog(
    prompt: InstallPromptState,
    resolveInstallPrompt: (allow: Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { resolveInstallPrompt(false) },
        title = { Text("Install extension") },
        text = { Text(prompt.message) },
        confirmButton = {
            TextButton(onClick = { resolveInstallPrompt(true) }) {
                Text("Install")
            }
        },
        dismissButton = {
            TextButton(onClick = { resolveInstallPrompt(false) }) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun PermissionPromptDialog(
    prompt: PermissionPromptState,
    resolvePermissionPrompt: (allow: Boolean) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { resolvePermissionPrompt(false) },
        title = { Text(prompt.title) },
        text = { Text(prompt.message) },
        confirmButton = {
            TextButton(onClick = { resolvePermissionPrompt(true) }) {
                Text("Allow")
            }
        },
        dismissButton = {
            TextButton(onClick = { resolvePermissionPrompt(false) }) {
                Text("Deny")
            }
        },
    )
}

@Composable
private fun InstallFailureDialog(
    message: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Extension install failed") },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("OK")
            }
        },
    )
}
