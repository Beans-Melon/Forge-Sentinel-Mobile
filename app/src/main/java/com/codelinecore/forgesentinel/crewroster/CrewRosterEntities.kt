package com.codelinecore.forgesentinel.crewroster

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

object DutyType {
    const val FLIGHT = "FLIGHT"
    const val STANDBY = "PSBY"
    const val LEAVE = "LVE"
    const val OFF = "OFF"
    const val REST = "REST"
    const val FAMILY = "FAMILY"
}

@Entity(tableName = "fs_roster_entries")
data class RosterEntryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val rosterDedupeId: String, // YYYY-MM-CODE
    val crewLabel: String = "Kamille",
    val dutyType: String = DutyType.FLIGHT,
    val title: String,
    val flightNumber: String? = null, // e.g. "QR 707"
    val originIata: String = "DOH",
    val destinationIata: String? = null, // e.g. "IAD"
    val destinationCity: String? = null,
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean = true,
    val emojiPrefix: String = "✈️",
    val terminal: String? = null,
    val gate: String? = null,
    val aircraftType: String? = null,
    val statusLabel: String = "SCHEDULED", // SCHEDULED, ON_TIME, DELAYED, EARLY, ACTIVE
    val delayMinutes: Int = 0,
    val syncedCalendarId: Long? = null,
    val calendarEventId: Long? = null,
    val includeInSync: Boolean = true,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "fs_roster_attachments")
data class EventAttachmentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val rosterEntryId: String,
    val displayName: String,
    val mimeType: String,
    val localPath: String,
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "fs_roster_checklists")
data class ChecklistItemEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val rosterEntryId: String,
    val label: String,
    val category: String = "Essentials",
    val isChecked: Boolean = false
)

@Entity(tableName = "fs_household_config")
data class HouseholdConfigEntity(
    @PrimaryKey val id: Int = 1,
    val crewName: String = "Kamille",
    val airlinePrefix: String = "QR",
    val baseIata: String = "DOH",
    val baseTimeZone: String = "Asia/Qatar",
    val includeEmojisInCalendar: Boolean = true,
    val targetCalendarId: Long = -1L,
    val targetCalendarName: String = "Primary",
    val workDaysCsv: String = "SUN,MON,TUE,WED,THU",
    val workStartHour: Int = 8,
    val workEndHour: Int = 17,
    val nannyDaysCsv: String = "SUN,MON,TUE,WED,THU",
    val nannyStartHour: Int = 8,
    val nannyEndHour: Int = 16,
    val homeOriginLabel: String = "Al Nasr, Doha",
    val flightApiProvider: String = "AERODATABOX", // AERODATABOX or AVIATIONSTACK
    val flightApiKey: String = "",
    val googleRoutesApiKey: String = ""
)
