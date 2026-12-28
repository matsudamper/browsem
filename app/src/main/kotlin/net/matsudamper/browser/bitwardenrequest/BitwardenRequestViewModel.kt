package net.matsudamper.browser.bitwardenrequest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.feature.bitwardenrequest.BitwardenCredentialRequest

internal class BitwardenRequestViewModel(
    requestId: String?,
    requestStore: BitwardenRequestStore,
    settingsRepository: SettingsRepository,
) : ViewModel() {
    private val request: BitwardenCredentialRequest? = requestStore.take(requestId)
    private val viewModelStateFlow = MutableStateFlow(ViewModelState())
    val eventHandler = Channel<(Event) -> Unit>(Channel.UNLIMITED)

    private val callbacks = object : BitwardenRequestUiState.Callbacks {
        override fun onStart(autofillServiceEnabled: Boolean) {
            viewModelStateFlow.update { it.copy(autofillServiceEnabled = autofillServiceEnabled) }
        }

        override fun onStop() {
            clearCredential()
        }

        override fun onUsernameChange(username: String) {
            viewModelStateFlow.update { it.copy(username = username) }
        }

        override fun onPasswordChange(password: String) {
            viewModelStateFlow.update { it.copy(password = password) }
        }

        override fun onClickCopyUsername() {
            val username = viewModelStateFlow.value.username
            eventHandler.trySend { it.copyToClipboard(username) }
        }

        override fun onClickCopyPassword() {
            val password = viewModelStateFlow.value.password
            eventHandler.trySend { it.copyToClipboard(password) }
        }

        override fun onClickFill() {
            val state = viewModelStateFlow.value
            request?.fill(username = state.username, password = state.password)
            clearCredential()
            eventHandler.trySend { it.close() }
        }

        override fun onClose() {
            eventHandler.trySend { it.close() }
        }
    }

    /** 要求が既に失われているときは null のまま */
    val uiState: StateFlow<BitwardenRequestUiState?> = combine(
        viewModelStateFlow,
        settingsRepository.settings,
    ) { state, settings ->
        val siteOrigin = request?.siteOrigin ?: return@combine null
        BitwardenRequestUiState(
            themeMode = settings.themeMode,
            siteOrigin = siteOrigin,
            username = state.username,
            password = state.password,
            autofillDisabledMessageVisible = !state.autofillServiceEnabled,
            fillButtonEnabled = state.username.isNotEmpty() || state.password.isNotEmpty(),
            usernameCopyButtonEnabled = state.username.isNotEmpty(),
            passwordCopyButtonEnabled = state.password.isNotEmpty(),
            callbacks = callbacks,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        if (request == null) {
            eventHandler.trySend { it.close() }
        }
    }

    override fun onCleared() {
        request?.cancel()
        clearCredential()
    }

    private fun clearCredential() {
        viewModelStateFlow.update { it.copy(username = "", password = "") }
    }

    interface Event {
        fun copyToClipboard(text: String)

        fun close()
    }

    private data class ViewModelState(
        val username: String = "",
        val password: String = "",
        val autofillServiceEnabled: Boolean = true,
    )
}
