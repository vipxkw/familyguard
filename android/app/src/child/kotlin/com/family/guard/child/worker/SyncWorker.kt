package com.family.guard.child.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.family.guard.child.engine.EnforcementState
import com.family.guard.child.engine.InstalledApps
import com.family.guard.child.engine.UsageTracker
import com.family.guard.data.remote.UsageItemDto
import com.family.guard.di.ServiceLocator
import java.util.concurrent.TimeUnit

/** 兜底同步：即使前台服务被系统杀掉，也能定期拉取策略、上报用量。 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // 已解除管控：不再上报用量和应用清单，也把周期任务停掉，
        // 否则家长那边已经「退出」，后台还在持续上传手机使用数据。
        if (EnforcementState.released(applicationContext)) {
            WorkManager.getInstance(applicationContext).cancelUniqueWork(WORK_NAME)
            return Result.success()
        }
        // 周期任务能把被杀掉的进程重新叫起来：顺手把常驻服务也拉起，拦截随之恢复
        runCatching { com.family.guard.child.service.GuardService.start(applicationContext) }
        val repository = ServiceLocator.repository
        val items = UsageTracker.topApps(applicationContext, 20)
            .map { UsageItemDto(it.pkg, it.label, it.minutes) }
        repository.saveLocalUsage(items)
        val policyResult = repository.refreshPolicy()
        repository.uploadUsage(items, 0)
        // 每次兜底同步顺带上报安装清单，家长端可及时看到新装应用
        val apps = InstalledApps.read(applicationContext)
        if (apps.isNotEmpty()) {
            repository.uploadApps(apps)
        }
        return if (policyResult.isSuccess) Result.success() else Result.retry()
    }

    companion object {
        private const val WORK_NAME = "guard_sync"

        fun enqueue(context: Context) {
            val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        /** 新装/卸载应用时立即跑一次，把安装时间尽快上报给服务端。 */
        fun runNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("guard_sync_now", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
