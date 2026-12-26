package net.matsudamper.browser

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * まだタブにしていない新規タブ要求を保持する。
 *
 * GeckoRuntime の初期化を待つ間は要求を受け取る画面が無い。その間に構成変更で Activity が
 * 作り直されても要求を失わないよう、Activity ではなく ViewModel が持つ。
 */
internal class PendingNewTabRequestsViewModel : ViewModel() {
    private val channel = Channel<NewTabRequest>(Channel.UNLIMITED)

    val requests: Flow<NewTabRequest> = channel.receiveAsFlow()

    fun enqueue(request: NewTabRequest): ChannelResult<Unit> {
        return channel.trySend(request)
    }
}
