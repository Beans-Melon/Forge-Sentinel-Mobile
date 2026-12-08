package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object FsCalendarTheme {
    val BgObsidian = Color(0xFF0B0D10)
    val CardSurface = Color(0xFF12161C)
    val GridBorder = Color(0xFF1E242E)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)

    val SentinelCyan = Color(0xFF06B6D4)
    val ForgeAmber = Color(0xFFF59E0B)
    val EmeraldPulse = Color(0xFF10B981)
    val VioletAccent = Color(0xFF8B5CF6)
    val CrimsonSignal = Color(0xFFEF4444)
    val SlateMuted = Color(0xFF64748B)

    val MonoBadge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        fontFeatureSettings = "tnum"
    )

    val MonoTime = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        fontFeatureSettings = "tnum"
    )

    val MonoClock = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        fontFeatureSettings = "tnum"
    )

    fun accentForCategory(category: String): Color = when (category) {
        EventCategory.FLIGHT, EventCategory.PERSONAL -> SentinelCyan
        EventCategory.WORK_BIM, EventCategory.STANDBY -> ForgeAmber
        EventCategory.LEAVE, EventCategory.FAMILY -> EmeraldPulse
        EventCategory.BIRTHDAY -> VioletAccent
        EventCategory.URGENT -> CrimsonSignal
        EventCategory.OFF_REST -> SlateMuted
        else -> SentinelCyan
    }

    fun eventsOnDate(events: List<FsEventEntity>, date: LocalDate, zone: ZoneId): List<FsEventEntity> {
        val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return events.filter { ev ->
            val evEnd = ev.endMillis.coerceAtLeast(ev.startMillis + 1L)
            ev.startMillis < dayEnd && evEnd > dayStart
        }.sortedWith(compareByDescending<FsEventEntity> { it.isAllDay }.thenBy { it.startMillis })
    }

    fun localDateOf(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}

@Composable
fun fsCalFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = FsCalendarTheme.SentinelCyan,
    unfocusedBorderColor = FsCalendarTheme.GridBorder,
    focusedTextColor = FsCalendarTheme.TextPrimary,
    unfocusedTextColor = FsCalendarTheme.TextPrimary,
    focusedLabelColor = FsCalendarTheme.SentinelCyan,
    unfocusedLabelColor = FsCalendarTheme.TextSecondary,
    cursorColor = FsCalendarTheme.SentinelCyan
)
