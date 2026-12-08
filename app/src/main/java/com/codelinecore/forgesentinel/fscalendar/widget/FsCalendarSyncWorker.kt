package com.codelinecore.forgesentinel.fscalendar.widget

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import com.codelinecore.forgesentinel.fscalendar.data.sync.CalendarContractSyncEngine
import java.util.concurrent.TimeUnit

class FsCalendarSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        runCatching {
            val dao = FsCalendarDatabase.getInstance(applicationContext).dao()
            if (CalendarContractSyncEngine.hasPermissions(applicationContext)) {
                val now = System.currentTimeMillis()
                CalendarContractSyncEngine.pullFromDeviceCalendars(
                    context = applicationContext,
                    dao = dao,
                    rangeStartMillis = now - 7L * 86_400_000L,
                    rangeEndMillis = now + 90L * 86_400_000L
                )
            }
            FsCalendarGlanceWidget().updateAll(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "fs_calendar_sync_and_widget_30m"

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<FsCalendarSyncWorker>(30, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                req
            )
        }

        fun triggerImmediate(context: Context) {
            WorkManager.getInstance(context).enqueue(
                OneTimeWorkRequestBuilder<FsCalendarSyncWorker>().build()
            )
        }
    }
}
