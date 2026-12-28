package net.matsudamper.browser

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import net.matsudamper.browser.SitePermissionDialogState.PermissionChoice
import net.matsudamper.browser.data.SitePermissionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SitePermissionDialogStateTest {
    private val pageCallbacks = mockk<GeckoBrowserTabUiState.PageCallbacks>(relaxed = true)
    private val state = SitePermissionDialogState(pageCallbacks)

    @Test
    fun `今回のみ許可は保存されず同じページの再要求では確認しない`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ASK)

        val first = requestCamera(HOST)
        state.confirmCamera(checkNotNull(state.cameraDialog), PermissionChoice.AllowOnce)
        assertTrue(first.await())

        val second = requestCamera(HOST)
        assertNull(state.cameraDialog)
        assertTrue(second.await())
        coVerify(exactly = 0) { pageCallbacks.onSaveCameraPermission(any(), any()) }
    }

    @Test
    fun `今回のみ許可はページを離れると再び確認する`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ASK)
        val first = requestCamera(HOST)
        state.confirmCamera(checkNotNull(state.cameraDialog), PermissionChoice.AllowOnce)
        first.await()

        state.resetForNewPage()

        val second = requestCamera(HOST)
        assertNotNull(state.cameraDialog)
        state.dismissCamera()
        assertFalse(second.await())
    }

    @Test
    fun `未回答の確認はページを離れると拒否として閉じる`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ASK)
        val request = requestCamera(HOST)
        assertNotNull(state.cameraDialog)

        state.resetForNewPage()

        assertNull(state.cameraDialog)
        assertFalse(request.await())
        coVerify(exactly = 0) { pageCallbacks.onSaveCameraPermission(any(), any()) }
    }

    @Test
    fun `設定の取得中に中断された要求は確認を表示しない`() = runBlocking {
        val permission = CompletableDeferred<SitePermissionState>()
        coEvery { pageCallbacks.findCameraPermission(any()) } coAnswers { permission.await() }
        val request = requestCamera(HOST)

        request.cancel()
        permission.complete(SitePermissionState.SITE_PERMISSION_ASK)
        request.join()

        assertNull(state.cameraDialog)
    }

    @Test
    fun `確認の表示中に要求が中断されるとダイアログを閉じる`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ASK)
        val request = requestCamera(HOST)
        assertNotNull(state.cameraDialog)

        request.cancelAndJoin()

        assertNull(state.cameraDialog)
    }

    @Test
    fun `アプリの権限不足の説明はページを離れると閉じる`() {
        state.showMissingAppPermissions(listOf(MediaCapturePermission.Camera))

        state.resetForNewPage()

        assertNull(state.missingAppPermissions)
    }

    @Test
    fun `今回のみ許可は別のホストに適用されない`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ASK)
        val first = requestCamera(HOST)
        state.confirmCamera(checkNotNull(state.cameraDialog), PermissionChoice.AllowOnce)
        first.await()

        val other = requestCamera("other.example.com")
        assertEquals("other.example.com", state.cameraDialog?.host)
        state.dismissCamera()
        assertFalse(other.await())
    }

    @Test
    fun `差し替わる前の確認への操作は新しい要求に適用しない`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ASK)
        val first = requestCamera(HOST)
        val firstDialog = checkNotNull(state.cameraDialog)
        val second = requestCamera("other.example.com")

        state.confirmCamera(firstDialog, PermissionChoice.Allow)

        assertFalse(first.await())
        assertEquals("other.example.com", state.cameraDialog?.host)
        coVerify(exactly = 0) { pageCallbacks.onSaveCameraPermission(any(), any()) }
        state.dismissCamera()
        assertFalse(second.await())
    }

    @Test
    fun `許可とブロックはサイト設定へ保存する`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ASK)

        val allowed = requestCamera(HOST)
        state.confirmCamera(checkNotNull(state.cameraDialog), PermissionChoice.Allow)
        assertTrue(allowed.await())
        coVerify(exactly = 1) {
            pageCallbacks.onSaveCameraPermission(HOST, SitePermissionState.SITE_PERMISSION_ALLOW)
        }

        val denied = requestCamera(HOST)
        state.confirmCamera(checkNotNull(state.cameraDialog), PermissionChoice.Deny)
        assertFalse(denied.await())
        coVerify(exactly = 1) {
            pageCallbacks.onSaveCameraPermission(HOST, SitePermissionState.SITE_PERMISSION_DENY)
        }
    }

    @Test
    fun `保存済みの設定がある場合は確認しない`() = runBlocking {
        givenCameraPermission(SitePermissionState.SITE_PERMISSION_DENY)
        val denied = requestCamera(HOST)
        assertNull(state.cameraDialog)
        assertFalse(denied.await())

        givenCameraPermission(SitePermissionState.SITE_PERMISSION_ALLOW)
        val allowed = requestCamera(HOST)
        assertNull(state.cameraDialog)
        assertTrue(allowed.await())
    }

    private fun givenCameraPermission(permission: SitePermissionState) {
        coEvery { pageCallbacks.findCameraPermission(any()) } returns permission
    }

    private fun CoroutineScope.requestCamera(host: String): Deferred<Boolean> {
        return async(start = CoroutineStart.UNDISPATCHED) {
            state.resolveMediaCapturePermission(host, MediaCapturePermission.Camera)
        }
    }

    private companion object {
        private const val HOST = "www.example.com"
    }
}
