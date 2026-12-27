package net.matsudamper.browser

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.matsudamper.browser.feature.webauthncompat.WebAuthnCompatWebExtension

internal data class MainStartupUiState(
    /** GeckoRuntime の準備ができるまでは false で、その間は読み込み表示を出す */
    val browserVisible: Boolean,
    val callbacks: Callbacks,
) {
    @Stable
    interface Callbacks {
        /**
         * 最初のフレームを描画したら呼ぶ。
         * GeckoRuntime の初期化をここから始めることで、スプラッシュ画面でのフリーズを防ぐ。
         */
        fun onFirstFrameDrawn()
    }
}

/**
 * 本体ブラウザの画面を出せるようになるまでの準備を担当する。
 * 構成変更後も準備済みの状態を保つため、Activity ではなく ViewModel が持つ。
 */
internal class MainStartupViewModel(
    private val geckoRuntimeInitializer: GeckoRuntimeInitializer,
    private val webAuthnCompatWebExtension: WebAuthnCompatWebExtension,
) : ViewModel() {
    private var startupRequested = false

    private val callbacks = object : MainStartupUiState.Callbacks {
        override fun onFirstFrameDrawn() {
            if (startupRequested) return
            startupRequested = true
            viewModelScope.launch {
                val runtime = geckoRuntimeInitializer.initialize()
                WebAuthnCompatStartup(
                    webAuthnCompatWebExtension = webAuthnCompatWebExtension,
                    runtime = runtime,
                ).awaitReady()
                uiStateFlow.update { it.copy(browserVisible = true) }
            }
        }
    }

    private val uiStateFlow: MutableStateFlow<MainStartupUiState> = MutableStateFlow(
        MainStartupUiState(
            browserVisible = false,
            callbacks = callbacks,
        ),
    )
    val uiState: StateFlow<MainStartupUiState> = uiStateFlow.asStateFlow()
}
