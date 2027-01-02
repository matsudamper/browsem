package net.matsudamper.browser.ui.settings.webapp

import androidx.compose.runtime.Stable

@Stable
data class WebAppRenameDialogUiState(
    val currentTitle: String,
    val listener: Listener,
) {
    @Stable
    interface Listener {
        fun onConfirm(title: String)
        fun onDismiss()
    }
}
