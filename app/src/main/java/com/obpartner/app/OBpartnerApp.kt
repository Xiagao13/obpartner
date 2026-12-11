package com.obpartner.app

import android.app.Application
import com.obpartner.app.worker.VaultSyncWorker

/**
 * OBpartner 应用程序入口
 * 启动时自动注册 15 分钟后台增量同步，确保不开 App 桌面组件也能持续自动更新
 */
class OBpartnerApp : Application() {

    override fun onCreate() {
        super.onCreate()
        VaultSyncWorker.schedulePeriodic(this)
    }
}
