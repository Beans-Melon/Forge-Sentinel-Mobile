package com.codelinecore.forgesentinel.crewroster

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.codelinecore.forgesentinel.R
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class ArrivalAlertWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val entryId = inputData.getString(KEY_ENTRY_ID) ?: return Result.success()
        val dao = CrewRosterDatabase.getInstance(applicationContext).crewRosterDao()
        val entry = dao.getEntryById(entryId) ?: return Result.success()

        val repo = FlightTelemetryRepository(applicationContext)
        val result = repo.enrichFlight(entry)
        val updated = result.updatedEntry

        val delay = updated.delayMinutes
        if (abs(delay) > 15) {
            val statusWord = if (delay > 0) "DELAYED by ${delay}m" else "EARLY by ${abs(delay)}m"
            val iconPrefix = if (delay > 0) "🔴🛬" else "🟢🛬"
            val flightLabel = updated.flightNumber ?: updated.title
            postPriorityNotification(
                id = entryId.hashCode(),
                title = "$iconPrefix FS CALENDAR: $flightLabel $statusWord",
                body = "${updated.crewLabel}'s return to ${updated.originIata} is now $statusWord. Tap to review arrival & DOH commute."
            )
        }
        return Result.success()
    }

    private fun postPriorityNotification(id: Int, title: String, body: String) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "FS CALENDAR Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Return-leg arrival delays, Doha commute alerts, and pre-flight reminders"
            }
            nm.createNotificationChannel(channel)
        }

        val openIntent = Intent(applicationContext, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            id,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fs)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(id, notif)
    }

    companion object {
        const val KEY_ENTRY_ID = "entry_id"
        const val CHANNEL_ID = "fs_calendar_alerts"

        /**
         * Schedules an inbound arrival check 3 hours before the return leg ends at DOH.
         */
        fun scheduleForEntry(context: Context, entry: RosterEntryEntity) {
            if (entry.dutyType != DutyType.FLIGHT) return
            val triggerAt = entry.endMillis - TimeUnit.HOURS.toMillis(3)
            val delayMs = (triggerAt - System.currentTimeMillis()).coerceAtLeast(0L)

            val work = OneTimeWorkRequestBuilder<ArrivalAlertWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setInputData(Data.Builder().putString(KEY_ENTRY_ID, entry.id).build())
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "fs_arrival_alert_${entry.id}",
                ExistingWorkPolicy.REPLACE,
                work
            )
        }
    }
}
