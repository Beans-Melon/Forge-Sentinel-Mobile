package com.codelinecore.forgesentinel.crewroster

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.codelinecore.forgesentinel.R
import java.util.concurrent.TimeUnit

class PreFlightChecklistWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val entryId = inputData.getString(KEY_ENTRY_ID) ?: return Result.success()
        val dao = CrewRosterDatabase.getInstance(applicationContext).crewRosterDao()
        val entry = dao.getEntryById(entryId) ?: return Result.success()

        ensureChecklistGenerated(dao, entry)

        val flag = CalendarEmojiMapper.flagForIata(entry.destinationIata)
        val destName = entry.destinationCity ?: entry.destinationIata ?: "Flight"
        postNotification(
            id = (entry.id + "_preflight").hashCode(),
            title = "🛫$flag FS CALENDAR: 24h Pre-Flight Checklist ($destName)",
            body = "Packing & crew prep checklist for ${entry.flightNumber ?: entry.title} is ready in FS CALENDAR."
        )
        return Result.success()
    }

    private fun postNotification(id: Int, title: String, body: String) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ArrivalAlertWorker.CHANNEL_ID,
                "FS CALENDAR Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            nm.createNotificationChannel(channel)
        }
        val intent = Intent(applicationContext, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            applicationContext,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(applicationContext, ArrivalAlertWorker.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fs)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(id, notif)
    }

    companion object {
        const val KEY_ENTRY_ID = "entry_id"

        suspend fun ensureChecklistGenerated(dao: CrewRosterDao, entry: RosterEntryEntity): List<ChecklistItemEntity> {
            val existing = dao.getChecklistOnce(entry.id)
            if (existing.isNotEmpty()) return existing

            val airport = CalendarEmojiMapper.resolveAirport(entry.destinationIata)
            val climate = airport?.climate ?: "TEMPERATE"
            val tripDays = ((entry.endMillis - entry.startMillis) / 86_400_000L).toInt().coerceAtLeast(1)

            val items = mutableListOf(
                ChecklistItemEntity(rosterEntryId = entry.id, label = "Crew ID, Passport & Valid Visas", category = "Documents"),
                ChecklistItemEntity(rosterEntryId = entry.id, label = "Uniform, Wings & Layover Lanyard", category = "Crew Gear"),
                ChecklistItemEntity(rosterEntryId = entry.id, label = "Universal Power Adapter & Power Bank", category = "Tech"),
                ChecklistItemEntity(rosterEntryId = entry.id, label = "Upload Boarding / Hotel Pass to FS Vault", category = "Documents")
            )

            when (climate) {
                "COLD" -> {
                    items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Warm Coat, Scarf & Thermal Layer", category = "Climate: Cold"))
                    items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Moisturizer & Lip Balm", category = "Climate: Cold"))
                }
                "TROPICAL" -> {
                    items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Breathable Layover Wear & Umbrella", category = "Climate: Tropical"))
                    items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Sunglasses & SPF Sunscreen", category = "Climate: Tropical"))
                }
                "DESERT" -> {
                    items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Light Modest Wear & Sunglasses", category = "Climate: Desert"))
                    items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Hydration Electrolytes", category = "Climate: Desert"))
                }
                else -> {
                    items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Light Jacket & Comfortable Walking Shoes", category = "Climate: Temperate"))
                }
            }

            if (tripDays >= 3) {
                items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Multi-Day Layover Outfits ($tripDays days)", category = "Long Layover"))
                items.add(ChecklistItemEntity(rosterEntryId = entry.id, label = "Confirm Household & Childcare Handoff", category = "Household"))
            }

            dao.upsertChecklistItems(items)
            return items
        }

        fun schedule24hBefore(context: Context, entry: RosterEntryEntity) {
            if (entry.dutyType != DutyType.FLIGHT) return
            val triggerAt = entry.startMillis - TimeUnit.HOURS.toMillis(24)
            val delayMs = (triggerAt - System.currentTimeMillis()).coerceAtLeast(0L)

            val work = OneTimeWorkRequestBuilder<PreFlightChecklistWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(Data.Builder().putString(KEY_ENTRY_ID, entry.id).build())
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "fs_preflight_${entry.id}",
                ExistingWorkPolicy.REPLACE,
                work
            )
        }
    }
}
