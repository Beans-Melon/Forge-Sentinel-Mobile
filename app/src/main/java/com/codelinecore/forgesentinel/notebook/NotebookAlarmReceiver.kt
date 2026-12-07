package com.codelinecore.forgesentinel.notebook

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.codelinecore.forgesentinel.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class NotebookAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_PRE_ALERT = "com.codelinecore.forgesentinel.notebook.ACTION_PRE_ALERT"
        const val ACTION_DISPATCH = "com.codelinecore.forgesentinel.notebook.ACTION_DISPATCH"
        const val ACTION_CANCEL_DISPATCH = "com.codelinecore.forgesentinel.notebook.ACTION_CANCEL_DISPATCH"
        const val EXTRA_ENTRY_ID = "entry_id"
        private const val CHANNEL_ID = "fs_notebook_alerts"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val entryId = intent?.getStringExtra(EXTRA_ENTRY_ID) ?: return
        val action = intent.action ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val appCtx = context.applicationContext
                val dao = NotebookDatabase.getInstance(appCtx).entryDao()
                val entry = dao.getById(entryId) ?: return@launch

                when (action) {
                    ACTION_CANCEL_DISPATCH -> {
                        dao.updateEmailStatus(entryId, NotebookEmailStatus.CANCELLED)
                        EmailDispatchScheduler.cancelEntry(appCtx, entryId)
                        dismissNotification(appCtx, entryId)
                        FsNotebookWidget().updateAll(appCtx)
                    }

                    ACTION_PRE_ALERT -> {
                        if (!entry.isEmailArmed || entry.emailStatus == NotebookEmailStatus.CANCELLED) return@launch
                        dao.updateEmailStatus(entryId, NotebookEmailStatus.PRE_ALERT)
                        postPreAlertNotification(appCtx, entry)
                        FsNotebookWidget().updateAll(appCtx)
                    }

                    ACTION_DISPATCH -> {
                        if (entry.isEmailArmed && entry.emailStatus != NotebookEmailStatus.CANCELLED) {
                            enqueueEmailWorker(appCtx, entryId)
                        } else if (!entry.isCompleted) {
                            postReminderNotification(appCtx, entry)
                            val nextAt = entry.triggerAtMillis?.let {
                                EmailDispatchScheduler.computeNextRepeatMillis(it, entry.repeatRule)
                            }
                            if (nextAt != null) {
                                val nextEntry = entry.copy(triggerAtMillis = nextAt, updatedAtMillis = System.currentTimeMillis())
                                dao.upsert(nextEntry)
                                EmailDispatchScheduler.scheduleEntry(appCtx, nextEntry)
                            }
                            FsNotebookWidget().updateAll(appCtx)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun enqueueEmailWorker(context: Context, entryId: String) {
        val req = OneTimeWorkRequestBuilder<EmailDispatchWorker>()
            .setInputData(Data.Builder().putString(EXTRA_ENTRY_ID, entryId).build())
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            EmailDispatchScheduler.uniqueWorkName(entryId),
            ExistingWorkPolicy.REPLACE,
            req
        )
    }

    private fun ensureChannel(context: Context): NotificationManager? {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return null
        val ch = NotificationChannel(CHANNEL_ID, "FS Notebook Reminders & Dispatch", NotificationManager.IMPORTANCE_HIGH)
        nm.createNotificationChannel(ch)
        return nm
    }

    private fun postPreAlertNotification(context: Context, entry: NotebookEntryEntity) {
        val nm = ensureChannel(context) ?: return
        val cancelIntent = Intent(context, NotebookAlarmReceiver::class.java).apply {
            action = ACTION_CANCEL_DISPATCH
            putExtra(EXTRA_ENTRY_ID, entry.id)
        }
        val cancelPi = PendingIntent.getBroadcast(
            context,
            entry.id.hashCode() + 99,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            context,
            entry.id.hashCode(),
            Intent(context, FsNotebookActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fs)
            .setContentTitle("Auto-Email Sending in 5 min")
            .setContentText("To: ${entry.emailTo ?: ""} · ${entry.emailSubject ?: entry.title}")
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(null, "Cancel Dispatch", cancelPi).build())
            .setAutoCancel(true)
            .build()
        nm.notify(notifId(entry.id), n)
    }

    private fun postReminderNotification(context: Context, entry: NotebookEntryEntity) {
        val nm = ensureChannel(context) ?: return
        val openPi = PendingIntent.getActivity(
            context,
            entry.id.hashCode(),
            Intent(context, FsNotebookActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fs)
            .setContentTitle(entry.title.ifBlank { "FS Notebook Reminder" })
            .setContentText(entry.body.ifBlank { "Scheduled reminder triggered." })
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()
        nm.notify(notifId(entry.id), n)
    }

    private fun dismissNotification(context: Context, entryId: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(notifId(entryId))
    }

    private fun notifId(entryId: String): Int = 8100 + (entryId.hashCode() and 0x0FFF)
}
