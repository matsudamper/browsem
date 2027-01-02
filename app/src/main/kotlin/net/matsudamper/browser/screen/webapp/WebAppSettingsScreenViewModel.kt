package net.matsudamper.browser.screen.webapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.matsudamper.browser.WebAppRenamer
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.data.ThemeMode
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.data.WebAppRepository
import net.matsudamper.browser.feature.webapk.WebApkManager
import net.matsudamper.browser.showsToolbarByDefault
import net.matsudamper.browser.ui.settings.webapp.WebAppRenameDialogUiState
import net.matsudamper.browser.ui.settings.webapp.WebAppSettingsScreenUiState

internal class WebAppSettingsScreenViewModel(
    private val webAppId: WebAppId,
    private val webAppRepository: WebAppRepository,
    private val webApkManager: WebApkManager,
    private val webAppRenamer: WebAppRenamer,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    val eventHandler = Channel<(Event) -> Unit>(Channel.UNLIMITED)

    private val isRenameDialogVisible = MutableStateFlow(false)

    private val callbacks = object : WebAppSettingsScreenUiState.Callbacks {
        override fun onClickTitle() {
            isRenameDialogVisible.value = true
        }

        override fun onChangeToolbarSwitch(checked: Boolean) {
            viewModelScope.launch {
                webAppRepository.setToolbarVisible(webAppId = webAppId, toolbarVisible = checked)
            }
        }
    }

    private val renameDialogListener = object : WebAppRenameDialogUiState.Listener {
        override fun onConfirm(title: String) {
            isRenameDialogVisible.value = false
            // 名前を変えると APK が更新されてこの画面が閉じることがあるため、途中で止めない
            viewModelScope.launch(NonCancellable) {
                val isRenamed = webAppRenamer.rename(webAppId = webAppId, title = title)
                if (!isRenamed) {
                    eventHandler.trySend { it.onRenameFailed() }
                }
            }
        }

        override fun onDismiss() {
            isRenameDialogVisible.value = false
        }
    }

    val screenState: StateFlow<ScreenState?> = combine(
        settingsRepository.settings,
        webAppRepository.observeWebApp(webAppId).onEach { webApp ->
            if (webApp == null) {
                eventHandler.trySend { it.onWebAppNotFound() }
            }
        },
        flow { emit(findToolbarDefault()) },
        isRenameDialogVisible,
    ) { settings, webApp, toolbarDefault, renameDialogVisible ->
        webApp?.let {
            ScreenState(
                themeMode = settings.themeMode,
                uiState = WebAppSettingsScreenUiState(
                    title = webApp.title,
                    startUrl = webApp.startUrl,
                    toolbarSwitchChecked = webApp.toolbarVisible ?: toolbarDefault,
                    renameDialog = if (renameDialogVisible) {
                        WebAppRenameDialogUiState(currentTitle = webApp.title, listener = renameDialogListener)
                    } else {
                        null
                    },
                    callbacks = callbacks,
                ),
            )
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = null,
    )

    private suspend fun findToolbarDefault(): Boolean {
        val display = withContext(Dispatchers.IO) { webApkManager.findInstalled(webAppId) }?.display
        return display == null || display.showsToolbarByDefault()
    }

    data class ScreenState(
        val themeMode: ThemeMode,
        val uiState: WebAppSettingsScreenUiState,
    )

    interface Event {
        fun onRenameFailed()

        /** バックアップの復元などで、アプリの登録だけが消えている */
        fun onWebAppNotFound()
    }
}
