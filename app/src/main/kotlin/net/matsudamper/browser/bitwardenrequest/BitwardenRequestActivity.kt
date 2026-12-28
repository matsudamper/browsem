package net.matsudamper.browser.bitwardenrequest

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.view.WindowManager
import android.view.autofill.AutofillManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.flow.receiveAsFlow
import net.matsudamper.browser.ui.common.BrowserTheme
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf

/**
 * 表示中のサイトのログイン情報を、端末の自動入力サービス (Bitwarden) から受け取る画面。
 *
 * ブラウザの画面と同じ Activity に置くと、フォーカスの残った GeckoView の入力欄も自動入力サービスへ
 * 一緒に渡り、どのサイトの候補を出すかが定まらない。
 */
internal class BitwardenRequestActivity : ComponentActivity() {
    private val viewModel: BitwardenRequestViewModel by viewModel {
        parametersOf(BitwardenRequestScreenParams(requestId = intent.getStringExtra(EXTRA_REQUEST_ID)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // スクリーンショットと履歴画面のサムネイルにログイン情報を残さない
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        setContent {
            LaunchedEffect(viewModel) {
                viewModel.eventHandler.receiveAsFlow().collect { handler -> handler(event) }
            }
            val currentUiState by viewModel.uiState.collectAsState()
            val uiState = currentUiState
            if (uiState != null) {
                LifecycleStartEffect(uiState.callbacks) {
                    uiState.callbacks.onStart(
                        autofillServiceEnabled = getSystemService(AutofillManager::class.java)?.isEnabled == true,
                    )
                    onStopOrDispose { uiState.callbacks.onStop() }
                }
                BrowserTheme(themeMode = uiState.themeMode) {
                    BitwardenRequestScreen(uiState = uiState)
                }
            }
        }
    }

    override fun finish() {
        // 自動入力サービスに、受け取ったログイン情報の保存を提案させない
        getSystemService(AutofillManager::class.java)?.cancel()
        super.finish()
    }

    private val event = object : BitwardenRequestViewModel.Event {
        override fun copyToClipboard(text: String) {
            val clip = ClipData.newPlainText("ログイン情報", text)
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
            getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
        }

        override fun close() {
            finish()
        }
    }

    companion object {
        private const val EXTRA_REQUEST_ID = "net.matsudamper.browser.extra.BITWARDEN_REQUEST_ID"

        fun createIntent(context: Context, requestId: String): Intent {
            return Intent(context, BitwardenRequestActivity::class.java)
                .putExtra(EXTRA_REQUEST_ID, requestId)
        }
    }
}

internal data class BitwardenRequestScreenParams(val requestId: String?)
