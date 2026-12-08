package com.codelinecore.forgesentinel.fscalendar.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

object EventCategory {
    const val FLIGHT = "FLIGHT"         // Sentinel Cyan (#06B6D4)
    const val PERSONAL = "PERSONAL"     // Sentinel Cyan (#06B6D4)
    const val WORK_BIM = "WORK_BIM"     // Forge Amber (#F59E0B)
    const val STANDBY = "PSBY"          // Forge Amber (#F59E0B)
    const val LEAVE = "LVE"             // Emerald Pulse (#10B981)
    const val FAMILY = "FAMILY"         // Emerald Pulse (#10B981)
    const val BIRTHDAY = "BIRTHDAY"     // Violet (#8B5CF6)
    const val URGENT = "URGENT"         // Crimson Signal (#EF4444)
    const val OFF_REST = "OFF"          // Slate Muted (#64748B)
}

@Entity(tableName = "fs_calendar_events")
data class FsEventEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val dedupeKey: String = UUID.randomUUID().toString(), // [FS_EVENT_ID:<dedupeKey>]
    val title: String,
    val description: String = "",
    val location: String = "",
    val category: String = EventCategory.PERSONAL,
    val emojiPrefix: String = "📅",
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean = false,
    val rrule: String? = null, // e.g. FREQ=WEEKLY;INTERVAL=1
    val reminderMinutes: Int = 30,
    val attendeesCsv: String = "",
    val confirmationCode: String? = null,
    // Flight / Crew metadata (optional)
    val personLabel: String = "",
    val flightNumber: String? = null,
    val originIata: String = "DOH",
    val destinationIata: String? = null,
    val destinationCity: String? = null,
    val terminal: String? = null,
    val gate: String? = null,
    val aircraftType: String? = null,
    val delayMinutes: Int = 0,
    val statusLabel: String = "SCHEDULED",
    // Two-way CalendarContract sync metadata
    val calendarId: Long? = null,
    val calendarEventId: Long? = null,
    val calendarLayerName: String = "Primary",
    val includeInSync: Boolean = true,
    val isFromExternalCalendar: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "fs_calendar_attachments")
data class EventAttachmentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val eventId: String,
    val displayName: String,
    val mimeType: String,
    val localPath: String,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "fs_calendar_checklists")
data class ChecklistItemEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val eventId: String,
    val label: String,
    val category: String = "Essentials",
    val isChecked: Boolean = false
)

@Entity(tableName = "fs_calendar_settings")
data class CalendarSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val personLabel: String = "Kamille",
    val airlinePrefix: String = "QR",
    val baseIata: String = "DOH",
    val baseTimeZone: String = "Asia/Qatar",
    val includeEmojisInGoogleCalendar: Boolean = true,
    val defaultTargetCalendarId: Long = -1L,
    val defaultTargetCalendarName: String = "Primary",
    val workDaysCsv: String = "SUN,MON,TUE,WED,THU",
    val workStartHour: Int = 8,
    val workEndHour: Int = 17,
    val nannyDaysCsv: String = "SUN,MON,TUE,WED,THU",
    val nannyStartHour: Int = 8,
    val nannyEndHour: Int = 16,
    val homeOriginLabel: String = "Al Nasr, Doha",
    val flightApiProvider: String = "AERODATABOX",
    val flightApiKey: String = "",
    val googleRoutesApiKey: String = ""
)
