package net.matsudamper.browser

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.receiveAsFlow
import net.matsudamper.browser.data.WebAppId
import net.matsudamper.browser.screen.webapp.WebAppSettingsScreenViewModel
import net.matsudamper.browser.ui.common.BrowserTheme
import net.matsudamper.browser.ui.settings.webapp.WebAppSettingsScreen
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

/** ウェブアプリごとにインストールした APK から、その APK のタスクの中で開く設定画面 */
internal class WebAppSettingsActivity : ComponentActivity() {
    private val visibleWebApks: VisibleWebApks by inject()
    private val webAppId: WebAppId?
        get() = (WebAppLaunchUri.parse(intent.data) as? WebAppLaunchTarget.Registered)?.webAppId

    private val event = object : WebAppSettingsScreenViewModel.Event {
        override fun onRenameFailed() {
            showToast("アプリの名前を変更できませんでした。時間をおいて再度お試しください")
        }

        override fun onWebAppNotFound() {
            showToast("アプリの登録が見つかりません。アプリを一度開いてからお試しください")
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val webAppId = webAppId
        if (webAppId == null) {
            finish()
            return
        }
        setContent {
            val viewModel: WebAppSettingsScreenViewModel = koinViewModel { parametersOf(webAppId) }
            LaunchedEffect(viewModel) {
                viewModel.eventHandler.receiveAsFlow().collect { handler -> handler(event) }
            }
            val currentScreenState by viewModel.screenState.collectAsState()
            val screenState = currentScreenState
            if (screenState != null) {
                BrowserTheme(themeMode = screenState.themeMode) {
                    WebAppSettingsScreen(
                        uiState = screenState.uiState,
                        onBack = ::finish,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        webAppId?.let { visibleWebApks.onShown(it) }
    }

    override fun onStop() {
        webAppId?.let { visibleWebApks.onHidden(it) }
        super.onStop()
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
