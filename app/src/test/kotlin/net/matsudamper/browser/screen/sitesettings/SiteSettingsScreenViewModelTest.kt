package net.matsudamper.browser.screen.sitesettings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import net.matsudamper.browser.MediaCapturePermission
import net.matsudamper.browser.data.SiteCameraSelection
import net.matsudamper.browser.data.SitePermissionState
import net.matsudamper.browser.data.SiteSettingsRepository
import net.matsudamper.browser.data.camera.CameraDevice
import net.matsudamper.browser.data.camera.CameraDeviceRepository
import net.matsudamper.browser.data.forminput.FormInputOrigin
import net.matsudamper.browser.data.forminput.FormInputRepository
import net.matsudamper.browser.ui.settings.site.SiteSettingsScreenUiState.DevicePermission
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SiteSettingsScreenViewModelTest {
    private var grantedPermissions = setOf<MediaCapturePermission>()
    private val siteSettingsRepository = mockk<SiteSettingsRepository> {
        every { requestedCameraPermission(HOST) } returns flowOf(SitePermissionState.SITE_PERMISSION_ALLOW)
        every { requestedMicrophonePermission(HOST) } returns flowOf(null)
        every { requestedGeolocationState(HOST) } returns flowOf(null)
        every { requestedAutoplayPermission(HOST) } returns flowOf(null)
    }
    private val cameraDeviceRepository = mockk<CameraDeviceRepository> {
        coEvery { getCameraDevices() } returns listOf()
    }
    private val formInputRepository = mockk<FormInputRepository> {
        every { observeSavedPathCount(any()) } returns flowOf(0)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `アプリに権限が無い間は保存済みの設定を表示しない`() {
        grantedPermissions = setOf()
        val viewModel = createViewModel()

        assertEquals(DevicePermission.MissingAppPermission, viewModel.uiState.value.cameraPermission)
    }

    @Test
    fun `アプリの設定で変更した権限を再表示時に反映する`() {
        grantedPermissions = setOf()
        val viewModel = createViewModel()

        grantedPermissions = setOf(MediaCapturePermission.Camera)
        viewModel.uiState.value.callbacks.refreshAppPermissions()
        assertEquals(
            DevicePermission.Selectable(SitePermissionState.SITE_PERMISSION_ALLOW),
            viewModel.uiState.value.cameraPermission,
        )

        grantedPermissions = setOf()
        viewModel.uiState.value.callbacks.refreshAppPermissions()
        assertEquals(DevicePermission.MissingAppPermission, viewModel.uiState.value.cameraPermission)
    }

    @Test
    fun `サイトが要求していない権限はアプリに権限が無くても表示しない`() {
        grantedPermissions = setOf()
        val viewModel = createViewModel()

        assertNull(viewModel.uiState.value.microphonePermission)
    }

    @Test
    fun `カメラの選択肢を向きごとにまとめる`() {
        grantedPermissions = setOf(MediaCapturePermission.Camera)
        every { siteSettingsRepository.requestedCameraSelection(HOST) } returns flowOf(SiteCameraSelection.Auto)
        coEvery { cameraDeviceRepository.getCameraDevices() } returns listOf(
            CameraDevice(id = "0", facing = CameraDevice.Facing.Back, equivalentFocalLengthMm = 24),
            CameraDevice(id = "1", facing = CameraDevice.Facing.Front, equivalentFocalLengthMm = 26),
            CameraDevice(id = "2", facing = CameraDevice.Facing.Back, equivalentFocalLengthMm = 13),
        )

        val viewModel = createViewModel()

        assertEquals(
            listOf("自動", "背面 1（24mm相当）", "背面 2（13mm相当）", "前面（26mm相当）"),
            viewModel.uiState.value.cameraOptions.map { it.label },
        )
    }

    private fun createViewModel(): SiteSettingsScreenViewModel {
        return SiteSettingsScreenViewModel(
            host = HOST,
            formInputOrigin = FormInputOrigin(scheme = "https", host = HOST, port = 443),
            siteSettingsRepository = siteSettingsRepository,
            cameraDeviceRepository = cameraDeviceRepository,
            formInputRepository = formInputRepository,
            geckoRuntime = mockk(),
            publicSuffixList = mockk(),
            isGrantedToApp = { it in grantedPermissions },
            securityInfo = null,
        )
    }

    private companion object {
        private const val HOST = "www.example.com"
    }
}
