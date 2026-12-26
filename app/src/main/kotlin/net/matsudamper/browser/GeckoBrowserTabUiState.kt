package net.matsudamper.browser

import androidx.compose.runtime.Stable

internal data class GeckoBrowserTabUiState(
    val browserTab: BrowserTab,
    val sessionCallbacks: SessionCallbacks,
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
}

/**
 * タブごとの [GeckoBrowserTabUiState] を使い回す。
 * 同じタブに毎回別のインスタンスを返すと、画面側がタブを差し替えたと判断してセッションを張り直す。
 */
internal class GeckoBrowserTabUiStateOwner(
    private val sessionLifecycleController: BrowserSessionLifecycleController,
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
        )
    }
}
