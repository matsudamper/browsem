package net.matsudamper.browser.bitwardenrequest

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
            viewModelStateFlow.update { it.copy(fillStatus = FillStatus.FILLING) }
            request?.fill(
                username = state.username,
                password = state.password,
                onResult = ::onFillResult,
            )
            viewModelScope.launch {
                delay(FILL_RESULT_TIMEOUT_MS)
                onFillResult(filled = false)
            }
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
            fillFailedMessageVisible = state.fillStatus == FillStatus.FAILED,
            // ページは 1 回の要求に 1 回しか応答を受け取れないため、失敗後は入力し直せない
            fillButtonEnabled = state.fillStatus == FillStatus.IDLE &&
                (state.username.isNotEmpty() || state.password.isNotEmpty()),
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

    private fun onFillResult(filled: Boolean) {
        if (viewModelStateFlow.value.fillStatus != FillStatus.FILLING) return
        if (filled) {
            clearCredential()
            eventHandler.trySend { it.close() }
        } else {
            // 入力できなかったときにコピーで対応できるよう、ログイン情報は残す
            viewModelStateFlow.update { it.copy(fillStatus = FillStatus.FAILED) }
        }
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
        val fillStatus: FillStatus = FillStatus.IDLE,
    )

    private enum class FillStatus { IDLE, FILLING, FAILED }

    companion object {
        private const val FILL_RESULT_TIMEOUT_MS = 3_000L
    }
}
