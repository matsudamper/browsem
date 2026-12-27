package net.matsudamper.browser.ui.extensions

import android.net.Uri
import androidx.compose.runtime.Stable

@Stable
data class ExtensionsScreenUiState(
    val callbacks: Callbacks,
    val loadingState: LoadingState,
    val errorMessage: String?,
    val uninstallingId: String?,
    val togglingId: String?,
    val isTogglingGlobal: Boolean,
    val isInstalling: Boolean,
) {
    interface Callbacks {
        fun refreshExtensions()

        /** ZIP / XPI ファイルを選択して拡張機能をインストールする */
        fun installExtensionFromFile()

        /** ファイルピッカーの結果を受け取る。キャンセル時は null */
        fun onExtensionFileSelected(uri: Uri?)

        fun setExtensionsGloballyEnabled(enabled: Boolean)
        fun dismissError()
    }

    sealed interface LoadingState {
        data object Loading : LoadingState

        data class Loaded(
            val extensions: List<ExtensionUiState>,
            val areExtensionsEnabled: Boolean,
        ) : LoadingState
    }

    @Stable
    data class ExtensionUiState(
        val id: String,
        val displayName: String,
        val version: String,
        val hasSettingsPage: Boolean,
        val isEnabled: Boolean,
        val isBuiltIn: Boolean,
        val listener: Listener,
    ) {
        @Stable
        interface Listener {
            fun onOpenSettings()
            fun onUninstall()
            fun onToggle(enabled: Boolean)
        }
    }
}

internal object PreviewExtensionListener : ExtensionsScreenUiState.ExtensionUiState.Listener {
    override fun onOpenSettings() = Unit
    override fun onUninstall() = Unit
    override fun onToggle(enabled: Boolean) = Unit
}
