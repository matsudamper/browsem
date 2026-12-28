package net.matsudamper.browser.bitwardenrequest

import java.util.UUID
import net.matsudamper.browser.feature.bitwardenrequest.BitwardenCredentialRequest

/**
 * ページからの要求を [BitwardenRequestActivity] へ渡す受け渡し口。
 * 要求は応答先を持ち Intent に載せられないため、Intent には識別子だけを載せる。
 */
internal class BitwardenRequestStore {
    private var pending: Pending? = null

    private class Pending(
        val requestId: String,
        val request: BitwardenCredentialRequest,
    )

    fun put(request: BitwardenCredentialRequest): String {
        pending?.request?.cancel()
        val requestId = UUID.randomUUID().toString()
        pending = Pending(requestId = requestId, request = request)
        return requestId
    }

    fun take(requestId: String?): BitwardenCredentialRequest? {
        val target = pending?.takeIf { it.requestId == requestId } ?: return null
        pending = null
        return target.request
    }
}
