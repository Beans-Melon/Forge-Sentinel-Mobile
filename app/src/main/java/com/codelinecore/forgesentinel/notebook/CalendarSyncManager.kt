package com.codelinecore.forgesentinel.notebook

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import java.util.Calendar
import java.util.TimeZone

data class ExternalCalendarEvent(
    val id: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val calendarName: String
)

object CalendarSyncManager {
    private const val FS_CAL_NAME = "FS Notebook"
    private const val FS_CAL_ACCOUNT = "fs_notebook_local"
    private const val FS_CAL_COLOR = 0xFF38BDF8.toInt()

    fun hasPermissions(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
    }

    fun readExternalEventsForMonth(
        context: Context,
        year: Int,
        monthZeroBased: Int
    ): List<ExternalCalendarEvent> {
        if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return emptyList()
        }
        val startCal = Calendar.getInstance().apply {
            set(year, monthZeroBased, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val endCal = (startCal.clone() as Calendar).apply {
            add(Calendar.MONTH, 1)
        }

        val out = mutableListOf<ExternalCalendarEvent>()
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startCal.timeInMillis)
        ContentUris.appendId(uriBuilder, endCal.timeInMillis)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME
        )

        try {
            context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val calName = c.getString(4) ?: "Calendar"
                    if (calName == FS_CAL_NAME) continue
                    out.add(
                        ExternalCalendarEvent(
                            id = c.getLong(0),
                            title = c.getString(1) ?: "(No title)",
                            startMillis = c.getLong(2),
                            endMillis = c.getLong(3),
                            calendarName = calName
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun ensureFsNotebookCalendarId(context: Context): Long? {
        if (!hasPermissions(context)) return null
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME
        )
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} = ?",
                arrayOf(FS_CAL_NAME),
                null
            )?.use { c ->
                if (c.moveToFirst()) return c.getLong(0)
            }

            // Create local "FS Notebook" calendar via sync adapter URI
            val calUri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, FS_CAL_ACCOUNT)
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build()

            val values = ContentValues().apply {
                put(CalendarContract.Calendars.ACCOUNT_NAME, FS_CAL_ACCOUNT)
                put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(CalendarContract.Calendars.NAME, FS_CAL_NAME)
                put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, FS_CAL_NAME)
                put(CalendarContract.Calendars.CALENDAR_COLOR, FS_CAL_COLOR)
                put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.CAL_ACCESS_OWNER)
                put(CalendarContract.Calendars.OWNER_ACCOUNT, FS_CAL_ACCOUNT)
                put(CalendarContract.Calendars.VISIBLE, 1)
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
                put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
            }
            val inserted: Uri? = context.contentResolver.insert(calUri, values)
            return inserted?.lastPathSegment?.toLongOrNull()
        } catch (_: Exception) {
            return null
        }
    }

    fun syncEntry(context: Context, entry: NotebookEntryEntity): Long? {
        if (!hasPermissions(context)) return entry.calendarEventId
        val triggerAt = entry.triggerAtMillis ?: return entry.calendarEventId
        val calId = ensureFsNotebookCalendarId(context) ?: return entry.calendarEventId

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calId)
            put(CalendarContract.Events.TITLE, entry.title.ifBlank { "FS Notebook Reminder" })
            put(CalendarContract.Events.DESCRIPTION, entry.body)
            put(CalendarContract.Events.DTSTART, triggerAt)
            put(CalendarContract.Events.DTEND, triggerAt + 30L * 60_000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            val rrule = when (entry.repeatRule) {
                NotebookRepeatRule.DAILY -> "FREQ=DAILY"
                NotebookRepeatRule.WEEKLY -> "FREQ=WEEKLY"
                NotebookRepeatRule.MONTHLY -> "FREQ=MONTHLY"
                else -> null
            }
            if (rrule != null) put(CalendarContract.Events.RRULE, rrule)
        }

        return try {
            val existingId = entry.calendarEventId
            if (existingId != null && existingId > 0L) {
                val updateUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingId)
                val updated = context.contentResolver.update(updateUri, values, null, null)
                if (updated > 0) return existingId
            }
            val inserted = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            inserted?.lastPathSegment?.toLongOrNull()
        } catch (_: Exception) {
            entry.calendarEventId
        }
    }

    fun deleteEvent(context: Context, eventId: Long?) {
        if (eventId == null || eventId <= 0L || !hasPermissions(context)) return
        try {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            context.contentResolver.delete(uri, null, null)
        } catch (_: Exception) {
        }
    }
}
