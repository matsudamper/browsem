package net.matsudamper.browser

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CompletableDeferred
import net.matsudamper.browser.data.SitePermissionState

/**
 * サイトごとの権限（カメラ・マイク・自動再生）の確認ダイアログ状態。
 *
 * 未設定のサイトではダイアログでユーザーの応答を待ち、選択をサイト設定へ永続化する。
 * アプリ自体に OS の権限が無い場合は、サイトの確認の代わりに設定への導線を表示する。
 */
@Stable
internal class SitePermissionDialogState(
    private val pageCallbacks: GeckoBrowserTabUiState.PageCallbacks,
) {
    /**
     * @param onResult true=許可(永続化), false=ブロック(永続化), null=今回のみ拒否
     */
    @Stable
    class MicrophoneDialog(
        val host: String,
        internal val onResult: (Boolean?) -> Unit,
    )

    /**
     * @param onResult 選択結果。null はダイアログを閉じただけ（今回のみ拒否）
     */
    @Stable
    class CameraDialog(
        val host: String,
        internal val onResult: (PermissionChoice?) -> Unit,
    )

    enum class PermissionChoice {
        /** 許可してサイト設定へ永続化する */
        Allow,

        /** 今回だけ許可し、永続化しない（次回も確認する） */
        AllowOnce,

        /** 却下してサイト設定へ永続化する */
        Deny,
    }

    /**
     * @param onResult 選択結果。null はダイアログを閉じただけ（今回のみ拒否）
     */
    @Stable
    class AutoplayDialog(
        val host: String,
        internal val onResult: (PermissionChoice?) -> Unit,
    )

    var cameraDialog by mutableStateOf<CameraDialog?>(null)
        private set

    var microphoneDialog by mutableStateOf<MicrophoneDialog?>(null)
        private set

    var autoplayDialog by mutableStateOf<AutoplayDialog?>(null)
        private set

    /** アプリに OS の権限が無いために使えなかった権限。null の場合はダイアログを表示しない */
    var missingAppPermissions by mutableStateOf<List<MediaCapturePermission>?>(null)
        private set

    private var cameraAllowedOnceHost: String? = null

    /** 別の要求の確認に差し替わった直後の操作が、表示していなかったサイトの許可にならないよう [dialog] を照合する */
    fun confirmCamera(dialog: CameraDialog, choice: PermissionChoice) {
        if (cameraDialog !== dialog) return
        cameraDialog = null
        dialog.onResult(choice)
    }

    fun dismissCamera() {
        val dialog = cameraDialog ?: return
        cameraDialog = null
        dialog.onResult(null)
    }

    fun showMissingAppPermissions(permissions: List<MediaCapturePermission>) {
        missingAppPermissions = permissions
    }

    fun dismissMissingAppPermissions() {
        missingAppPermissions = null
    }

    /**
     * 「今回のみ許可」はページを離れるまで有効なため、ページの読み込み開始時に呼ぶ。
     * 前のページへの応答が次のページの許可にならないよう、未回答の確認も拒否として閉じる
     */
    fun resetForNewPage() {
        dismissCamera()
        dismissMissingAppPermissions()
        cameraAllowedOnceHost = null
    }

    fun confirmMicrophone(allow: Boolean) {
        val dialog = microphoneDialog ?: return
        microphoneDialog = null
        dialog.onResult(allow)
    }

    fun dismissMicrophone() {
        val dialog = microphoneDialog ?: return
        microphoneDialog = null
        dialog.onResult(null)
    }

    fun confirmAutoplay(choice: PermissionChoice) {
        val dialog = autoplayDialog ?: return
        autoplayDialog = null
        dialog.onResult(choice)
    }

    fun dismissAutoplay() {
        val dialog = autoplayDialog ?: return
        autoplayDialog = null
        dialog.onResult(null)
    }

    /** 要求があったことを記録し、「サイトの設定」画面に項目を表示できるようにする */
    suspend fun recordRequested(host: String, permissions: List<MediaCapturePermission>) {
        permissions.forEach { permission ->
            when (permission) {
                MediaCapturePermission.Camera -> pageCallbacks.onCameraPermissionRequested(host)
                MediaCapturePermission.Microphone -> pageCallbacks.onMicrophonePermissionRequested(host)
            }
        }
    }

    /** サイト設定でブロックされている権限が 1 つでも含まれるか */
    suspend fun isAnyBlocked(host: String, permissions: List<MediaCapturePermission>): Boolean {
        return permissions.any { permission ->
            val state = when (permission) {
                MediaCapturePermission.Camera -> pageCallbacks.findCameraPermission(host)
                MediaCapturePermission.Microphone -> pageCallbacks.findMicrophonePermission(host)
            }
            state == SitePermissionState.SITE_PERMISSION_DENY
        }
    }

    suspend fun resolveMediaCapturePermission(host: String, permission: MediaCapturePermission): Boolean {
        return when (permission) {
            MediaCapturePermission.Camera -> resolveCameraPermission(host)
            MediaCapturePermission.Microphone -> resolveMicrophonePermission(host)
        }
    }

    /**
     * サイトごとのカメラ権限を解決する。
     * 未設定 (ASK) の場合は確認ダイアログを表示してユーザーの応答を待つ。
     * 「許可」「ブロック」はサイト設定として永続化する。
     * カメラの切り替えなどで 1 ページから何度も要求されるため、「今回のみ許可」はページを離れるまで有効とする。
     */
    private suspend fun resolveCameraPermission(host: String): Boolean {
        pageCallbacks.onCameraPermissionRequested(host)
        when (pageCallbacks.findCameraPermission(host)) {
            SitePermissionState.SITE_PERMISSION_ALLOW -> return true
            SitePermissionState.SITE_PERMISSION_DENY -> return false
            else -> Unit
        }
        if (cameraAllowedOnceHost == host) return true
        // 表示中のダイアログが残っている場合は今回のみ拒否として閉じる
        dismissCamera()
        val result = CompletableDeferred<PermissionChoice?>()
        val shownDialog = CameraDialog(host) { choice ->
            result.complete(choice)
        }
        cameraDialog = shownDialog
        val choice = try {
            result.await()
        } finally {
            // 要求が中断された場合に、応答先のないダイアログを残さない
            if (cameraDialog === shownDialog) cameraDialog = null
        }
        return when (choice) {
            PermissionChoice.Allow -> {
                pageCallbacks.onSaveCameraPermission(host, SitePermissionState.SITE_PERMISSION_ALLOW)
                true
            }

            PermissionChoice.AllowOnce -> {
                cameraAllowedOnceHost = host
                true
            }

            PermissionChoice.Deny -> {
                pageCallbacks.onSaveCameraPermission(host, SitePermissionState.SITE_PERMISSION_DENY)
                false
            }

            null -> false
        }
    }

    /**
     * サイトごとのマイク権限を解決する。
     * 未設定 (ASK) の場合は確認ダイアログを表示してユーザーの応答を待ち、
     * 許可/ブロックの選択をサイト設定として永続化する。
     */
    private suspend fun resolveMicrophonePermission(host: String): Boolean {
        // 要求があったことを記録し、「サイトの設定」画面にマイクの項目を表示できるようにする
        pageCallbacks.onMicrophonePermissionRequested(host)
        when (pageCallbacks.findMicrophonePermission(host)) {
            SitePermissionState.SITE_PERMISSION_ALLOW -> return true
            SitePermissionState.SITE_PERMISSION_DENY -> return false
            else -> Unit
        }
        // 表示中のダイアログが残っている場合は今回のみ拒否として閉じる
        val dialog = microphoneDialog
        if (dialog != null) {
            microphoneDialog = null
            dialog.onResult(null)
        }
        val result = CompletableDeferred<Boolean?>()
        val shownDialog = MicrophoneDialog(host) { allow ->
            result.complete(allow)
        }
        microphoneDialog = shownDialog
        val choice = try {
            result.await()
        } finally {
            // 要求が中断された場合に、応答先のないダイアログを残さない
            if (microphoneDialog === shownDialog) microphoneDialog = null
        }
        if (choice != null) {
            pageCallbacks.onSaveMicrophonePermission(
                host = host,
                state = if (choice) {
                    SitePermissionState.SITE_PERMISSION_ALLOW
                } else {
                    SitePermissionState.SITE_PERMISSION_DENY
                },
            )
        }
        return choice == true
    }

    /**
     * サイトごとの自動再生（音声付きメディア）の許可を解決する。
     * 未設定 (ASK) の場合は確認ダイアログを表示してユーザーの応答を待つ。
     * 「許可」「却下」はサイト設定として永続化し、「今回のみ許可」と未選択は
     * 永続化しないため次回の要求でも再びダイアログを表示する。
     */
    suspend fun resolveAutoplayPermission(host: String): Boolean {
        // 要求があったことを記録し、「サイトの設定」画面に自動再生の項目を表示できるようにする
        pageCallbacks.onAutoplayPermissionRequested(host)
        when (pageCallbacks.findAutoplayPermission(host)) {
            SitePermissionState.SITE_PERMISSION_ALLOW -> return true
            SitePermissionState.SITE_PERMISSION_DENY -> return false
            else -> Unit
        }
        // 表示中のダイアログが残っている場合は今回のみ拒否として閉じる
        val dialog = autoplayDialog
        if (dialog != null) {
            autoplayDialog = null
            dialog.onResult(null)
        }
        val result = CompletableDeferred<PermissionChoice?>()
        autoplayDialog = AutoplayDialog(host) { choice ->
            result.complete(choice)
        }
        val persistedState = when (val choice = result.await()) {
            PermissionChoice.Allow -> SitePermissionState.SITE_PERMISSION_ALLOW

            PermissionChoice.Deny -> SitePermissionState.SITE_PERMISSION_DENY

            // 今回のみ許可・未選択は永続化せず ASK のままにして、次回も確認する
            PermissionChoice.AllowOnce, null -> return choice == PermissionChoice.AllowOnce
        }
        pageCallbacks.onSaveAutoplayPermission(host = host, state = persistedState)
        return persistedState == SitePermissionState.SITE_PERMISSION_ALLOW
    }
}
