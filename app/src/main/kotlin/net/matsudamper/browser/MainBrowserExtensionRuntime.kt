package net.matsudamper.browser

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.resolvedExtensionsEnabled
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

private const val TAG = "MainBrowserExtensionRuntime"
private const val MAX_WARMUP_RETRIES = 5
private const val WARMUP_RETRY_DELAY_MS = 1200L

/**
 * 本体ブラウザが GeckoRuntime に張る、拡張機能まわりの delegate を管理する。
 *
 * @param onCreateTab 拡張機能が要求したタブを作成し、そのセッションを返す
 */
internal class MainBrowserExtensionRuntime(
    private val runtime: GeckoRuntime,
    private val settingsRepository: SettingsRepository,
    private val extensionRuntimeCoordinator: ExtensionRuntimeCoordinator,
    private val webExtensionActionController: WebExtensionActionController,
    private val scope: CoroutineScope,
    private val onCreateTab: suspend (url: String, active: Boolean) -> GeckoSession,
) {
    val installer = WebExtensionInstaller(
        runtime = runtime,
        onExtensionReady = { extension -> applyExtensionAvailability(listOf(extension)) },
    )

    @Volatile
    private var extensionsGloballyEnabled: Boolean = true
    private var warmUpCompleted = false
    private var warmUpInProgress = false

    fun start() {
        scope.launch {
            // 拡張機能の delegate 登録はコールバック内で同期的に行うため、設定値を先に読んで保持する。
            extensionsGloballyEnabled = settingsRepository.settings.first().resolvedExtensionsEnabled()
            launch {
                settingsRepository.settings.collect { settings ->
                    extensionsGloballyEnabled = settings.resolvedExtensionsEnabled()
                }
            }
            runtime.settings.setExtensionsWebAPIEnabled(true)
            runtime.webExtensionController.setPromptDelegate(installer.promptDelegate)
            runtime.webExtensionController.setAddonManagerDelegate(installer.addonManagerDelegate)
            // 拡張プロセスのクラッシュ閾値超過時に spawning を再有効化するための delegate。
            // これがないと一度プロセスがダウンすると webRequest 系 API が永続的に死んだままになる。
            runtime.webExtensionController.setExtensionProcessDelegate(installer.extensionProcessDelegate)
            warmUp()
            extensionRuntimeCoordinator.setOnExtensionReady(::setupDelegatesForExtension)
        }
    }

    /** インストール済みの拡張機能の一覧取得に失敗したままのとき、画面へ戻った機会に取り直す */
    fun warmUp() {
        if (warmUpCompleted || warmUpInProgress) return
        warmUpInProgress = true
        scope.launch {
            repeat(MAX_WARMUP_RETRIES) { attempt ->
                try {
                    val extensions = runtime.webExtensionController.list().awaitGecko()
                    warmUpCompleted = true
                    warmUpInProgress = false
                    // 起動時点ですでにインストール済みの拡張機能にも delegate を設定する。
                    applyExtensionAvailability(extensions.orEmpty())
                    return@launch
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    Log.w(TAG, "WebExtension warmup に失敗: ${attempt + 1}/$MAX_WARMUP_RETRIES", error)
                }
                delay(WARMUP_RETRY_DELAY_MS)
            }
            warmUpInProgress = false
            Log.w(TAG, "WebExtension warmup を ${MAX_WARMUP_RETRIES}回リトライしても失敗")
        }
    }

    fun close() {
        installer.cleanup()
        extensionRuntimeCoordinator.clearOnExtensionReady()
        if (runtime.webExtensionController.getPromptDelegate() === installer.promptDelegate) {
            runtime.webExtensionController.setPromptDelegate(null)
        }
        // setAddonManagerDelegate / setExtensionProcessDelegate には getter が公開されておらず、
        // promptDelegate のように所有者チェックを行えない。作り直された側が登録した delegate まで
        // 外してしまわないよう、ここでは解除しない。次の start で必ず上書き登録される。
    }

    /**
     * 拡張機能が利用可能になった時点で delegate を張らないと chrome.tabs.create などのリスナーが
     * 不在になるため、事前に読んだ設定値を使って同期的に登録する。
     */
    private fun applyExtensionAvailability(extensions: List<WebExtension>) {
        if (extensionsGloballyEnabled) {
            extensions.forEach { extension -> setupDelegatesForExtension(extension) }
            return
        }
        ExtensionGlobalController.applyGlobalEnabled(
            runtime = runtime,
            extensions = extensions,
            globallyEnabled = false,
        )
    }

    /**
     * 拡張機能 (主に AdGuard 等のユーザーインストール拡張) が ready になったタイミングで
     * 必要な runtime-level delegate を登録する。
     * `setTabDelegate` を設定しないと AdGuard の "フィルタリングログ" 等の chrome.tabs.create
     * 呼び出しが GeckoView:WebExtension:NewTab のリスナー不在で失敗し、拡張機能内部の
     * 多くの処理がフェイルする（結果として webRequest blocking もスキップされる）。
     */
    private fun setupDelegatesForExtension(extension: WebExtension) {
        webExtensionActionController.attachExtension(extension)
        // ビルトイン拡張機能 (ThemeColor/Media/FindInPage/MockLocation) は session-level の
        // MessageDelegate で完結する設計のため runtime-level delegate は不要。
        if (extension.isBuiltIn) return
        extension.setTabDelegate(
            object : WebExtension.TabDelegate {
                override fun onNewTab(
                    source: WebExtension,
                    details: WebExtension.CreateTabDetails,
                ): GeckoResult<GeckoSession> {
                    val url = details.url ?: "about:blank"
                    val active = details.active != false
                    val result = GeckoResult<GeckoSession>()
                    scope.launch {
                        try {
                            result.complete(onCreateTab(url, active))
                        } catch (e: Throwable) {
                            result.completeExceptionally(e)
                        }
                    }
                    return result
                }

                override fun onOpenOptionsPage(source: WebExtension) {
                    val optionsPageUrl = source.metaData.optionsPageUrl
                    if (optionsPageUrl.isNullOrBlank()) return
                    scope.launch {
                        onCreateTab(optionsPageUrl, true)
                    }
                }
            },
        )
    }
}
