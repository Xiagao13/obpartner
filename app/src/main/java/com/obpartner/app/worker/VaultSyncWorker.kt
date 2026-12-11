package com.obpartner.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.obpartner.app.data.StorageManager
import com.obpartner.app.notification.NotificationHelper
import com.obpartner.app.widget.core.WidgetRefreshManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * 后台静默增量同步 Worker：
 * 1. 每 15 分钟自动增量扫描 Obsidian 笔记库（未改动文件走 fileCache 直接跳过，极低功耗）
 * 2. 自动为新增/修改的未来日程重建精准闹钟
 * 3. 推送刷新全部桌面日历与待办微件（同步更新当前时间红线、已过日程柔灰与跨天日期）
 */
class VaultSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            withContext(Dispatchers.IO) {
                val storageManager = StorageManager(applicationContext)
                val (events, _, _) = storageManager.scanVault()

                val bridge = storageManager.getActiveBridgeConfig()
                if (bridge?.notifications?.enabled != false) {
                    val advanceMinutes = bridge?.notifications?.advanceMinutes ?: 0
                    val helper = NotificationHelper(applicationContext)
                    events.forEach { ev ->
                        try {
                            helper.scheduleEventAlarm(ev, advanceMinutes)
                        } catch (_: Exception) {}
                    }
                }

                WidgetRefreshManager.refreshAll(applicationContext)
            }
            Result.success()
        } catch (_: Exception) {
            Result.success()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "obpartner_vault_periodic_sync"
        private const val IMMEDIATE_WORK_NAME = "obpartner_vault_immediate_sync"

        /**
         * 注册 15 分钟周期后台静默同步（幂等，已存在则保持原周期不重复创建）
         */
        fun schedulePeriodic(context: Context) {
            try {
                val request = PeriodicWorkRequestBuilder<VaultSyncWorker>(
                    15, TimeUnit.MINUTES
                ).build()
                WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } catch (_: Exception) {}
        }

        /**
         * 立即触发一次后台增量同步并刷新全部桌面组件（供桌面手动同步按钮 / 开机自启调用）
         */
        fun triggerImmediateSync(context: Context) {
            try {
                val request = OneTimeWorkRequestBuilder<VaultSyncWorker>().build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    IMMEDIATE_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            } catch (_: Exception) {}
        }
    }
}
