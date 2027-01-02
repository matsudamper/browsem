package net.matsudamper.browser.feature.webapk

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.File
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

    /** OS の確認画面を出し、ユーザーが答えて結果が出るまで待つ */
    suspend fun install(apk: File, packageName: String): WebApkInstallResult {
        val sessionId = withContext(Dispatchers.IO) { createSession(apk, packageName) }
        val action = "${context.packageName}.WEBAPK_INSTALL_STATUS.$sessionId"
        val statuses = Channel<Intent>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                statuses.trySend(intent)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        return try {
            packageInstaller.openSession(sessionId).use { session ->
                session.commit(createStatusIntent(sessionId, action).intentSender)
            }
            statuses.receiveAsFlow().mapNotNull { handleStatus(it) }.first()
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private fun createSession(apk: File, packageName: String): Int {
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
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

    private fun createStatusIntent(sessionId: Int, action: String): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            sessionId,
            Intent(action).setPackage(context.packageName),
            // OS が結果を extra に書き込むため、変更可能にする必要がある
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }

    /** @return ユーザーの確認待ちで、まだ結果が出ていなければ null */
    private suspend fun handleStatus(intent: Intent): WebApkInstallResult? {
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        return when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirmIntent == null) {
                    WebApkInstallResult.Failed(message)
                } else {
                    foregroundActivityStarter.start(confirmIntent)
                    null
                }
            }

            PackageInstaller.STATUS_SUCCESS -> WebApkInstallResult.Installed

            PackageInstaller.STATUS_FAILURE_ABORTED -> WebApkInstallResult.Aborted

            else -> WebApkInstallResult.Failed(message)
        }
    }
}
