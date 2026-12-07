package com.codelinecore.forgesentinel.notebook

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

object EmailDispatchScheduler {
    private const val PRE_ALERT_LEAD_MS = 5L * 60_000L

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return am.canScheduleExactAlarms()
    }

    fun exactAlarmSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun scheduleEntry(context: Context, entry: NotebookEntryEntity) {
        cancelEntry(context, entry.id)
        val triggerAt = entry.triggerAtMillis ?: return
        if (entry.isCompleted) return
        if (entry.isEmailArmed && entry.emailStatus == NotebookEmailStatus.CANCELLED) return

        val now = System.currentTimeMillis()
        if (triggerAt <= now) return

        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return

        // 5-minute pre-send alert with Cancel action for armed emails
        if (entry.isEmailArmed) {
            val preAt = triggerAt - PRE_ALERT_LEAD_MS
            if (preAt > now) {
                val prePi = buildPendingIntent(context, entry.id, NotebookAlarmReceiver.ACTION_PRE_ALERT, 1)
                setAlarmCompat(context, am, preAt, prePi)
            }
        }

        // Exact trigger alarm
        val dispatchPi = buildPendingIntent(context, entry.id, NotebookAlarmReceiver.ACTION_DISPATCH, 2)
        setAlarmCompat(context, am, triggerAt, dispatchPi)
    }

    fun cancelEntry(context: Context, entryId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am != null) {
            am.cancel(buildPendingIntent(context, entryId, NotebookAlarmReceiver.ACTION_PRE_ALERT, 1))
            am.cancel(buildPendingIntent(context, entryId, NotebookAlarmReceiver.ACTION_DISPATCH, 2))
        }
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(uniqueWorkName(entryId))
    }

    @JvmStatic
    fun rescheduleAllFromBoot(context: Context) {
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val entries = NotebookDatabase.getInstance(appCtx).entryDao().getScheduledEntries()
            for (entry in entries) {
                scheduleEntry(appCtx, entry)
            }
        }
    }

    fun uniqueWorkName(entryId: String): String = "fs_notebook_dispatch_$entryId"

    fun computeNextRepeatMillis(currentTrigger: Long, repeatRule: String?): Long? {
        val cal = Calendar.getInstance().apply { timeInMillis = currentTrigger }
        when (repeatRule) {
            NotebookRepeatRule.DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
            NotebookRepeatRule.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, 1)
            NotebookRepeatRule.MONTHLY -> cal.add(Calendar.MONTH, 1)
            else -> return null
        }
        return cal.timeInMillis
    }

    private fun setAlarmCompat(context: Context, am: AlarmManager, triggerAt: Long, pi: PendingIntent) {
        try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    private fun buildPendingIntent(
        context: Context,
        entryId: String,
        action: String,
        salt: Int
    ): PendingIntent {
        val intent = Intent(context, NotebookAlarmReceiver::class.java).apply {
            this.action = action
            putExtra(NotebookAlarmReceiver.EXTRA_ENTRY_ID, entryId)
        }
        val reqCode = (entryId.hashCode() * 31) + salt
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
