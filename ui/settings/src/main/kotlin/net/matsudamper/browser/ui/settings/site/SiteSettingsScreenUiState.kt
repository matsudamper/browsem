package net.matsudamper.browser.ui.settings.site

import androidx.compose.runtime.Stable
import net.matsudamper.browser.data.SiteGeolocationState
import net.matsudamper.browser.data.SitePermissionState

@Stable
data class SiteSettingsScreenUiState(
    val callbacks: Callbacks,
    val host: String,
    /** カメラ権限の状態。サイトから一度も要求されていない場合は null で、項目を表示しない */
    val cameraPermission: DevicePermission?,
    /** 使用するカメラの選択肢。選べるカメラが複数ない場合は空で、項目を表示しない */
    val cameraOptions: List<CameraOption>,
    /** マイク権限の状態。サイトから一度も要求されていない場合は null で、項目を表示しない */
    val microphonePermission: DevicePermission?,
    /** 位置情報の扱い。サイトから一度も要求されていない場合は null で、項目を表示しない */
    val geolocationState: SiteGeolocationState?,
    /**
     * 音声付きメディアの自動再生の状態。
     * サイトから一度も要求されていない場合は null で、項目を表示しない
     */
    val autoplayPermission: SitePermissionState?,
    /** TLS 証明書の表示情報。タブから取得できない場合は null で、項目を表示しない */
    val tlsCertificate: TlsCertificate?,
    /** 削除確認ダイアログの対象。null の場合はダイアログを表示しない */
    val clearDataConfirmDialog: ClearDataType?,
    /** 削除完了スナックバーのメッセージ。表示後に consumeClearDataResultMessage で消費する */
    val clearDataResultMessage: String?,
    /** 保存されたフォーム入力の path 数。0 のときは項目を表示しない */
    val savedFormInputPathCount: Int,
) {
    @Stable
    sealed interface DevicePermission {
        data class Selectable(val state: SitePermissionState) : DevicePermission

        /** アプリ自体に OS の権限が無く、サイトごとの設定が効かない */
        data object MissingAppPermission : DevicePermission
    }

    @Stable
    sealed interface TlsCertificate {
        /** HTTPS で保護されていない接続 */
        data object Insecure : TlsCertificate

        /** 保護された接続の証明書詳細 */
        data class Available(
            val subjectCommonName: String,
            val issuer: String,
            val validFrom: String,
            val validUntil: String,
            val sha256Fingerprint: String,
        ) : TlsCertificate
    }

    @Stable
    data class CameraOption(
        val label: String,
        val selected: Boolean,
        val listener: Listener,
    ) {
        interface Listener {
            fun onClick()
        }
    }

    enum class ClearDataType {
        Cookie,
        Cache,
    }

    interface Callbacks {
        fun setCameraPermission(state: SitePermissionState)
        fun setMicrophonePermission(state: SitePermissionState)
        fun setGeolocationState(state: SiteGeolocationState)
        fun setAutoplayPermission(state: SitePermissionState)
        fun requestClearData(type: ClearDataType)
        fun confirmClearData()
        fun dismissClearDataConfirm()
        fun consumeClearDataResultMessage()
        fun openSavedFormInputs()
        fun openAppSettings()

        /** アプリの設定から戻ったときに、OS の権限の変更を表示へ反映する */
        fun refreshAppPermissions()

        /** OS の位置情報権限要求の結果。許可された場合のみ「実際の位置情報」を保存する */
        fun onLocationPermissionResult(granted: Boolean)
    }
}
