package net.matsudamper.browser

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import net.matsudamper.browser.data.WebAppId

internal class WebAppApkUpdateWorker(
    context: Context,
    params: WorkerParameters,
    private val webAppApkUpdater: WebAppApkUpdater,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val webAppId = inputData.getString(KEY_WEB_APP_ID)?.let { WebAppId(it) } ?: return Result.failure()
        return if (webAppApkUpdater.update(webAppId)) Result.success() else Result.retry()
    }

    companion object {
        private const val KEY_WEB_APP_ID = "web_app_id"
        private const val CHECK_DELAY_DAYS = 1L
        private const val RETRY_DELAY_MINUTES = 30L

        /** 使っているアプリだけを、多くても 1 日に 1 回確認する */
        fun schedule(context: Context, webAppId: WebAppId) {
            // 確認なしでアプリを更新する手段が無い
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
            val request = OneTimeWorkRequestBuilder<WebAppApkUpdateWorker>()
                .setInputData(workDataOf(KEY_WEB_APP_ID to webAppId.value))
                .setInitialDelay(CHECK_DELAY_DAYS, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_DELAY_MINUTES, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "web_apk_update_${webAppId.value}",
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
