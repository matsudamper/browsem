package net.matsudamper.browser

import kotlinx.coroutines.flow.StateFlow

internal class MainBrowserSession(
    val tabController: BrowserTabController,
    val sessionLifecycleController: BrowserSessionLifecycleController,
    val externalTabIds: StateFlow<Set<String>>,
    val externalTabInitialUrls: StateFlow<Map<String, String>>,
)

/**
 * 本体ブラウザのタブ管理を、画面ごとの ViewModel へ配る。
 * タブ管理は [BrowserViewModel] が生成と破棄を受け持つため、DI の定義にはできない。
 */
internal class MainBrowserSessionHolder {
    private var current: MainBrowserSession? = null

    fun attach(session: MainBrowserSession) {
        current = session
    }

    /**
     * 終了した画面の破棄が、作り直された画面の attach より後に届くことがある。
     * 自分が載せたものだけを外す。
     */
    fun detach(session: MainBrowserSession) {
        if (current === session) {
            current = null
        }
    }

    fun find(): MainBrowserSession? = current

    fun require(): MainBrowserSession {
        return checkNotNull(current) { "本体ブラウザの BrowserViewModel が生成される前に参照されました" }
    }
}
