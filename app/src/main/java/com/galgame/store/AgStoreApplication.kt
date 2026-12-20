package com.galgame.store

import android.app.Application
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.galgame.store.data.sync.CatalogSyncWorker
import java.util.concurrent.TimeUnit

/**
 * 应用入口：只负责登记 R6.4 的后台同步任务。
 *
 * 约束：联网 + 电量不低；6 小时一次；失败按指数退避重试。
 * 后台任务失败时保留旧目录与旧匹配关系，不清空索引（由 Worker 保证原子写入）。
 */
class AgStoreApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        scheduleCatalogSync()
    }

    private fun scheduleCatalogSync() {
        val request = PeriodicWorkRequestBuilder<CatalogSyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        runCatching {
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }

    private companion object {
        const val WORK_NAME = "r6-catalog-sync"
    }
}
