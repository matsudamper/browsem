package net.matsudamper.browser.ui.settings.webapp

import androidx.compose.runtime.Stable

@Stable
data class WebAppSettingsScreenUiState(
    val title: String,
    val startUrl: String,
    val toolbarSwitchChecked: Boolean,
    val renameDialog: WebAppRenameDialogUiState?,
    val callbacks: Callbacks,
) {
    @Stable
    interface Callbacks {
        fun onClickTitle()
        fun onChangeToolbarSwitch(checked: Boolean)
    }
}
