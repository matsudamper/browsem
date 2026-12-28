package net.matsudamper.browser.bitwardenrequest

import androidx.compose.runtime.Stable
import net.matsudamper.browser.data.ThemeMode

internal data class BitwardenRequestUiState(
    val themeMode: ThemeMode,
    val siteOrigin: String,
    val username: String,
    val password: String,
    val autofillDisabledMessageVisible: Boolean,
    val fillFailedMessageVisible: Boolean,
    val fillButtonEnabled: Boolean,
    val usernameCopyButtonEnabled: Boolean,
    val passwordCopyButtonEnabled: Boolean,
    val callbacks: Callbacks,
) {
    @Stable
    interface Callbacks {
        fun onStart(autofillServiceEnabled: Boolean)

        fun onStop()

        fun onUsernameChange(username: String)

        fun onPasswordChange(password: String)

        fun onClickCopyUsername()

        fun onClickCopyPassword()

        fun onClickFill()

        fun onClose()
    }
}
