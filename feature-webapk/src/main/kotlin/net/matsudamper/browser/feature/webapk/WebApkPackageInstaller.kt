package net.matsudamper.browser.feature.webapk

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

internal class WebApkPackageInstaller(
    private val context: Context,
    private val foregroundActivityStarter: ForegroundActivityStarter,
) {
    private val packageInstaller = context.packageManager.packageInstaller

    /**
     * 結果が出るまで待つ
     * @param asksUser true なら OS の確認画面を出す。false なら、OS が確認を求めたときにインストールを取りやめる
     */
    suspend fun install(apk: File, packageName: String, asksUser: Boolean): WebApkInstallResult {
        val sessionId = withContext(Dispatchers.IO) { createSession(apk, packageName, asksUser) }
        val result = awaitResult(asksUser = asksUser) { statusReceiver ->
            packageInstaller.openSession(sessionId).use { it.commit(statusReceiver) }
        }
        return when (result.status) {
            PackageInstaller.STATUS_SUCCESS -> WebApkInstallResult.Installed

            PackageInstaller.STATUS_FAILURE_ABORTED -> WebApkInstallResult.Aborted

            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                packageInstaller.abandonSession(sessionId)
                WebApkInstallResult.Aborted
            }

            else -> WebApkInstallResult.Failed(result.message)
        }
    }

    /**
     * OS の確認画面を出し、ユーザーが答えて結果が出るまで待つ
     * @return ユーザーが断るなどして削除されなければ false
     */
    suspend fun uninstall(packageName: String): Boolean {
        val result = awaitResult(asksUser = true) { statusReceiver ->
            packageInstaller.uninstall(packageName, statusReceiver)
        }
        return result.status == PackageInstaller.STATUS_SUCCESS
    }

    private suspend fun awaitResult(asksUser: Boolean, startOperation: (statusReceiver: IntentSender) -> Unit): OperationResult {
        val action = "${context.packageName}.WEBAPK_STATUS.${UUID.randomUUID()}"
        val statuses = Channel<Intent>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                statuses.trySend(intent)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        return try {
            startOperation(createStatusIntent(action).intentSender)
            statuses.receiveAsFlow().mapNotNull { handleStatus(intent = it, asksUser = asksUser) }.first()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private fun createSession(apk: File, packageName: String, asksUser: Boolean): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            if (!asksUser && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = packageInstaller.createSession(params)
        try {
            packageInstaller.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
            }
        } catch (e: Exception) {
            packageInstaller.abandonSession(sessionId)
            throw e
        }
        return sessionId
    }

    private fun createStatusIntent(action: String): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            0,
            Intent(action).setPackage(context.packageName),
            // OS が結果を extra に書き込むため、変更可能にする必要がある
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }

    /** @return ユーザーの確認待ちで、まだ結果が出ていなければ null */
    private suspend fun handleStatus(intent: Intent, asksUser: Boolean): OperationResult? {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val confirmIntent = if (status == PackageInstaller.STATUS_PENDING_USER_ACTION && asksUser) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            null
        }
        return if (confirmIntent == null) {
            OperationResult(
                status = status,
                message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
            )
        } else {
            foregroundActivityStarter.start(confirmIntent)
            null
        }
    }

    private class OperationResult(
        val status: Int,
        val message: String?,
    )
}
