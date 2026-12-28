package net.matsudamper.browser.bitwardenrequest

import android.os.Looper
import java.time.Duration
import kotlinx.coroutines.flow.flowOf
import io.mockk.every
import io.mockk.mockk
import net.matsudamper.browser.data.BrowserSettings
import net.matsudamper.browser.data.SettingsRepository
import net.matsudamper.browser.feature.bitwardenrequest.BitwardenCredentialRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class BitwardenRequestViewModelTest {
    private val responses = mutableListOf<String>()
    private val store = BitwardenRequestStore()

    @Test
    fun `画面が見えなくなるとログイン情報を消す`() {
        val viewModel = createViewModel(store.put(createRequest()))
        viewModel.callbacks().onUsernameChange("user")
        viewModel.callbacks().onPasswordChange("secret")

        viewModel.callbacks().onStop()

        val uiState = viewModel.currentUiState()
        assertEquals("", uiState?.username)
        assertEquals("", uiState?.password)
        assertEquals(false, uiState?.fillButtonEnabled)
        assertEquals(listOf<String>(), responses)
    }

    @Test
    fun `ページの結果が届くまでは画面を閉じず入力し直せない`() {
        val viewModel = createViewModel(store.put(createRequest()))
        viewModel.callbacks().onUsernameChange("user")
        viewModel.callbacks().onPasswordChange("secret")

        viewModel.callbacks().onClickFill()

        val response = JSONObject(responses.single())
        assertEquals("user", response.getString("username"))
        assertEquals("secret", response.getString("password"))
        assertEquals(false, viewModel.currentUiState()?.fillButtonEnabled)
        assertEquals(false, viewModel.isCloseRequested())
    }

    @Test
    fun `ページの結果が届かなければログイン情報を残して失敗を伝える`() {
        val viewModel = createViewModel(store.put(createRequest()))
        viewModel.callbacks().onPasswordChange("secret")

        viewModel.callbacks().onClickFill()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))

        val uiState = viewModel.currentUiState()
        assertEquals(true, uiState?.fillFailedMessageVisible)
        assertEquals("secret", uiState?.password)
        assertEquals(true, uiState?.passwordCopyButtonEnabled)
        assertEquals(false, viewModel.isCloseRequested())
    }

    @Test
    fun `要求が失われていれば画面を閉じる`() {
        val viewModel = createViewModel("unknown")

        assertEquals(true, viewModel.isCloseRequested())
        assertNull(viewModel.currentUiState())
    }

    @Test
    fun `新しい要求が来たら受け取られていない要求を取り消す`() {
        val staleId = store.put(createRequest())
        val latestId = store.put(createRequest())

        assertEquals(listOf("null"), responses)
        assertNull(store.take(staleId))
        assertNotNull(store.take(latestId))
        assertNull(store.take(latestId))
    }

    private fun createRequest() = BitwardenCredentialRequest(
        siteOrigin = "https://account.example.com",
        onRespond = { responses.add(it) },
    )

    private fun createViewModel(requestId: String): BitwardenRequestViewModel {
        val settingsRepository = mockk<SettingsRepository>()
        every { settingsRepository.settings } returns flowOf(BrowserSettings.getDefaultInstance())
        return BitwardenRequestViewModel(
            requestId = requestId,
            requestStore = store,
            settingsRepository = settingsRepository,
        )
    }

    private fun BitwardenRequestViewModel.isCloseRequested(): Boolean {
        var closed = false
        eventHandler.tryReceive().getOrNull()?.invoke(
            object : BitwardenRequestViewModel.Event {
                override fun copyToClipboard(text: String) = Unit

                override fun close() {
                    closed = true
                }
            },
        )
        return closed
    }

    private fun BitwardenRequestViewModel.currentUiState(): BitwardenRequestUiState? {
        shadowOf(Looper.getMainLooper()).idle()
        return uiState.value
    }

    private fun BitwardenRequestViewModel.callbacks() = checkNotNull(currentUiState()).callbacks
}
