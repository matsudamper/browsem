package net.matsudamper.browser.feature.bitwardenrequest

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BitwardenCredentialRequestTest {
    private val responses = mutableListOf<String>()
    private val request = BitwardenCredentialRequest(
        siteOrigin = "https://example.com",
        onRespond = { responses.add(it) },
    )

    @Test
    fun `入力の結果は 1 回だけ伝える`() {
        val results = mutableListOf<BitwardenCredentialRequest.FillResult>()
        request.fill(username = "user", password = "secret", onResult = { results.add(it) })

        request.notifyFillResult(BitwardenCredentialRequest.FillResult.USERNAME_ONLY)
        request.notifyFillResult(BitwardenCredentialRequest.FillResult.FILLED)

        assertEquals(listOf(BitwardenCredentialRequest.FillResult.USERNAME_ONLY), results)
    }

    @Test
    fun `入力した後に取り消してもページへの応答は変わらない`() {
        request.fill(username = "user", password = "secret", onResult = {})

        request.cancel()

        assertEquals(1, responses.size)
    }
}
