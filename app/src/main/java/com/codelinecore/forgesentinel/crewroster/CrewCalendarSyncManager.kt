package com.codelinecore.forgesentinel.crewroster

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.util.TimeZone

data class DeviceCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val isPrimary: Boolean
)

/**
 * Module 1: Google Calendar Sync & Deduplication Manager via CalendarContract.
 * Embeds [FS_ROSTER_ID:YYYY-MM-CODE] in event descriptions so re-syncing updates
 * existing events cleanly without creating duplicates.
 */
object CrewCalendarSyncManager {
    private const val DEDUPE_PREFIX = "[FS_ROSTER_ID:"

    fun hasCalendarPermissions(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
    }

    fun listWritableCalendars(context: Context): List<DeviceCalendarInfo> {
        if (!hasCalendarPermissions(context)) return emptyList()
        val out = mutableListOf<DeviceCalendarInfo>()
        val proj = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                proj,
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                "${CalendarContract.Calendars.IS_PRIMARY} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    out.add(
                        DeviceCalendarInfo(
                            id = c.getLong(0),
                            displayName = c.getString(1) ?: "Calendar",
                            accountName = c.getString(2) ?: "",
                            isPrimary = c.getInt(3) == 1
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun syncEntries(
        context: Context,
        entries: List<RosterEntryEntity>,
        targetCalendarId: Long,
        includeEmojis: Boolean
    ): Map<String, Long> {
        if (!hasCalendarPermissions(context) || targetCalendarId <= 0L) return emptyMap()
        val syncedIds = mutableMapOf<String, Long>()

        for (entry in entries) {
            if (!entry.includeInSync) continue
            val eventId = upsertSingleEvent(context, entry, targetCalendarId, includeEmojis)
            if (eventId != null && eventId > 0L) {
                syncedIds[entry.id] = eventId
            }
        }
        return syncedIds
    }

    fun upsertSingleEvent(
        context: Context,
        entry: RosterEntryEntity,
        targetCalendarId: Long,
        includeEmojis: Boolean
    ): Long? {
        if (!hasCalendarPermissions(context) || targetCalendarId <= 0L) return entry.calendarEventId
        val dedupeTag = "$DEDUPE_PREFIX${entry.rosterDedupeId}]"
        val existingId = entry.calendarEventId ?: findExistingEventIdByTag(context, targetCalendarId, dedupeTag)

        val summary = CalendarEmojiMapper.formatCalendarSummary(entry, includeEmojis)
        val location = buildString {
            if (entry.dutyType == DutyType.FLIGHT && !entry.destinationIata.isNullOrBlank()) {
                append("${entry.originIata} ⇄ ${entry.destinationIata}")
                entry.destinationCity?.let { append(" · $it") }
                entry.terminal?.let { append(" · T$it") }
            } else {
                append("Doha (${entry.originIata})")
            }
        }
        val description = buildString {
            append("FS CALENDAR\n")
            entry.flightNumber?.let { append("Flight: $it\n") }
            entry.aircraftType?.let { append("Aircraft: $it\n") }
            if (entry.delayMinutes != 0) append("Schedule Delta: ${entry.delayMinutes} min\n")
            append("\n").append(dedupeTag)
        }

        val tz = if (entry.isAllDay) "UTC" else TimeZone.getDefault().id
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, targetCalendarId)
            put(CalendarContract.Events.TITLE, summary)
            put(CalendarContract.Events.EVENT_LOCATION, location)
            put(CalendarContract.Events.DESCRIPTION, description)
            put(CalendarContract.Events.DTSTART, entry.startMillis)
            put(CalendarContract.Events.DTEND, entry.endMillis)
            put(CalendarContract.Events.ALL_DAY, if (entry.isAllDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, tz)
        }

        return try {
            if (existingId != null && existingId > 0L) {
                val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingId)
                val count = context.contentResolver.update(uri, values, null, null)
                if (count > 0) return existingId
            }
            val inserted = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            inserted?.lastPathSegment?.toLongOrNull()
        } catch (_: Exception) {
            entry.calendarEventId
        }
    }

    private fun findExistingEventIdByTag(context: Context, calendarId: Long, tag: String): Long? {
        try {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events._ID),
                "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
                arrayOf(calendarId.toString(), "%$tag%"),
                null
            )?.use { c ->
                if (c.moveToFirst()) return c.getLong(0)
            }
        } catch (_: Exception) {
        }
        return null
    }
}
