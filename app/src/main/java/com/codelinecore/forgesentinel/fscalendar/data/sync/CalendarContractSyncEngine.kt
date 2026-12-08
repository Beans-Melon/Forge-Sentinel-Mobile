package com.codelinecore.forgesentinel.fscalendar.data.sync

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDao
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarEmojiMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.TimeZone

data class DeviceCalendarLayer(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val isPrimary: Boolean
)

/**
 * Bidirectional two-way Google Calendar sync via Android CalendarContract.
 * Uses [FS_EVENT_ID:<dedupeKey>] tags to prevent duplicate events on re-sync.
 */
object CalendarContractSyncEngine {

    private const val TAG_PREFIX = "[FS_EVENT_ID:"

    fun hasPermissions(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
    }

    fun listWritableCalendars(context: Context): List<DeviceCalendarLayer> {
        if (!hasPermissions(context)) return emptyList()
        val out = mutableListOf<DeviceCalendarLayer>()
        val proj = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                proj,
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                "${CalendarContract.Calendars.IS_PRIMARY} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    out.add(
                        DeviceCalendarLayer(
                            id = c.getLong(0),
                            displayName = c.getString(1) ?: "Calendar",
                            accountName = c.getString(2) ?: "",
                            isPrimary = c.getInt(3) == 1
                        )
                    )
                }
            }
        }
        return out
    }

    suspend fun pushEvents(
        context: Context,
        events: List<FsEventEntity>,
        targetCalendarId: Long,
        includeEmojis: Boolean
    ): Map<String, Long> = withContext(Dispatchers.IO) {
        if (!hasPermissions(context) || targetCalendarId <= 0L) return@withContext emptyMap()
        val synced = mutableMapOf<String, Long>()
        for (ev in events) {
            if (!ev.includeInSync || ev.isFromExternalCalendar) continue
            val calId = ev.calendarId ?: targetCalendarId
            val eventId = upsertSingleEvent(context, ev, calId, includeEmojis)
            if (eventId != null && eventId > 0L) {
                synced[ev.id] = eventId
            }
        }
        synced
    }

    fun upsertSingleEvent(
        context: Context,
        event: FsEventEntity,
        targetCalendarId: Long,
        includeEmojis: Boolean
    ): Long? {
        if (!hasPermissions(context) || targetCalendarId <= 0L) return event.calendarEventId
        val dedupeTag = "$TAG_PREFIX${event.dedupeKey}]"
        val existingId = event.calendarEventId ?: findExistingByTag(context, targetCalendarId, dedupeTag)

        val title = CalendarEmojiMapper.formatCalendarTitle(event, includeEmojis)
        val desc = buildString {
            if (event.description.isNotBlank()) append(event.description.trim()).append("\n")
            if (!event.confirmationCode.isNullOrBlank()) append("Ref: ${event.confirmationCode}\n")
            append(dedupeTag)
        }

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, targetCalendarId)
            put(CalendarContract.Events.TITLE, title)
            put(CalendarContract.Events.EVENT_LOCATION, event.location)
            put(CalendarContract.Events.DESCRIPTION, desc)
            put(CalendarContract.Events.DTSTART, event.startMillis)
            put(CalendarContract.Events.DTEND, event.endMillis.coerceAtLeast(event.startMillis + 1_800_000L))
            put(CalendarContract.Events.ALL_DAY, if (event.isAllDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            if (!event.rrule.isNullOrBlank()) {
                put(CalendarContract.Events.RRULE, event.rrule)
            }
        }

        return try {
            if (existingId != null && existingId > 0L) {
                val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingId)
                context.contentResolver.update(uri, values, null, null)
                existingId
            } else {
                val inserted = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                val newId = inserted?.lastPathSegment?.toLongOrNull()
                if (newId != null && event.reminderMinutes > 0) {
                    val rem = ContentValues().apply {
                        put(CalendarContract.Reminders.EVENT_ID, newId)
                        put(CalendarContract.Reminders.MINUTES, event.reminderMinutes)
                        put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                    }
                    runCatching { context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, rem) }
                }
                newId
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Pulls events from Android's Google Calendars (two-way read sync) into Room.
     */
    suspend fun pullFromDeviceCalendars(
        context: Context,
        dao: FsCalendarDao,
        rangeStartMillis: Long,
        rangeEndMillis: Long
    ): Int = withContext(Dispatchers.IO) {
        if (!hasPermissions(context)) return@withContext 0
        var importedCount = 0

        val calMap = listWritableCalendars(context).associateBy { it.id }
        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, rangeStartMillis)
        ContentUris.appendId(uriBuilder, rangeEndMillis)

        val proj = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY
        )

        runCatching {
            context.contentResolver.query(uriBuilder.build(), proj, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val calEventId = c.getLong(0)
                    val calId = c.getLong(1)
                    val title = c.getString(2)?.trim().orEmpty()
                    if (title.isBlank()) continue
                    val desc = c.getString(3).orEmpty()
                    // Skip events originally pushed by FS Calendar
                    if (desc.contains(TAG_PREFIX)) continue

                    val existing = dao.getEventByCalendarEventId(calEventId)
                    val loc = c.getString(4).orEmpty()
                    val begin = c.getLong(5)
                    val end = c.getLong(6).coerceAtLeast(begin + 1_800_000L)
                    val allDay = c.getInt(7) == 1
                    val (emoji, cat) = CalendarEmojiMapper.inferEmojiAndCategory("$title $loc")
                    val layerName = calMap[calId]?.displayName ?: "Google Calendar"

                    val entity = (existing ?: FsEventEntity(
                        dedupeKey = "gcal_$calEventId",
                        title = title,
                        startMillis = begin,
                        endMillis = end
                    )).copy(
                        title = title,
                        description = desc,
                        location = loc,
                        category = existing?.category ?: cat,
                        emojiPrefix = existing?.emojiPrefix ?: emoji,
                        startMillis = begin,
                        endMillis = end,
                        isAllDay = allDay,
                        calendarId = calId,
                        calendarEventId = calEventId,
                        calendarLayerName = layerName,
                        isFromExternalCalendar = true,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    dao.upsertEvent(entity)
                    importedCount++
                }
            }
        }
        importedCount
    }

    fun deleteCalendarEvent(context: Context, calendarEventId: Long) {
        if (!hasPermissions(context) || calendarEventId <= 0L) return
        runCatching {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, calendarEventId)
            context.contentResolver.delete(uri, null, null)
        }
    }

    private fun findExistingByTag(context: Context, calendarId: Long, tag: String): Long? {
        return runCatching {
            context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events._ID),
                "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
                arrayOf(calendarId.toString(), "%$tag%"),
                null
            )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.getOrNull()
    }
}
