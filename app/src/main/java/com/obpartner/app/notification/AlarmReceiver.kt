package com.obpartner.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.obpartner.app.data.StorageManager
import com.obpartner.app.worker.VaultSyncWorker

/**
 * 精准闹钟广播接收器（支持开机后自动重建未来日程闹钟与后台同步调度）
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                VaultSyncWorker.schedulePeriodic(context)
                VaultSyncWorker.triggerImmediateSync(context)
                val storageManager = StorageManager(context)
                val bridge = storageManager.getActiveBridgeConfig()
                if (bridge?.notifications?.enabled == false) return
                val advanceMinutes = bridge?.notifications?.advanceMinutes ?: 0
                val helper = NotificationHelper(context)
                storageManager.getCachedVaultFast().forEach { ev ->
                    helper.scheduleEventAlarm(ev, advanceMinutes)
                }
            }
            NotificationHelper.ACTION_TRIGGER_ALARM -> {
                val eventId = intent.getStringExtra(NotificationHelper.EXTRA_EVENT_ID) ?: ""
                val title = intent.getStringExtra(NotificationHelper.EXTRA_EVENT_TITLE) ?: "日程待办"
                val path = intent.getStringExtra(NotificationHelper.EXTRA_EVENT_PATH) ?: return
                val time = intent.getLongExtra(NotificationHelper.EXTRA_EVENT_TIME, System.currentTimeMillis())
                val relPath = intent.getStringExtra(NotificationHelper.EXTRA_EVENT_VAULT_REL_PATH)

                val notificationHelper = NotificationHelper(context)
                notificationHelper.showEventNotification(eventId, title, path, time, relPath)
            }
        }
    }
}
