package com.codelinecore.forgesentinel.fscalendar.domain.parser

import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class SoloParentAlert(
    val date: LocalDate,
    val dateFormatted: String,
    val flightTitle: String,
    val uncoveredLabel: String,
    val badge: String = "🟡👨‍👧"
)

data class MutualFreeWindow(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val dayCount: Int,
    val rangeLabel: String,
    val summary: String,
    val badge: String = "😎"
)

data class FreeTimeGap(
    val startLabel: String,
    val endLabel: String,
    val durationLabel: String
)

object CalendarIntelligence {

    private val DAY_MAP = mapOf(
        "SUN" to DayOfWeek.SUNDAY, "MON" to DayOfWeek.MONDAY, "TUE" to DayOfWeek.TUESDAY,
        "WED" to DayOfWeek.WEDNESDAY, "THU" to DayOfWeek.THURSDAY, "FRI" to DayOfWeek.FRIDAY,
        "SAT" to DayOfWeek.SATURDAY
    )

    fun computeSoloParentAlerts(
        events: List<FsEventEntity>,
        settings: CalendarSettingsEntity
    ): List<SoloParentAlert> {
        val zone = runCatching { ZoneId.of(settings.baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
        val today = LocalDate.now(zone)
        val workDays = parseDays(settings.workDaysCsv)
        val nannyDays = parseDays(settings.nannyDaysCsv)
        val fmt = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US)

        val alerts = mutableListOf<SoloParentAlert>()
        events.filter {
            it.category == EventCategory.FLIGHT && it.endMillis >= System.currentTimeMillis() - 86_400_000L
        }.forEach { flight ->
            val startD = Instant.ofEpochMilli(flight.startMillis).atZone(zone).toLocalDate()
            val endD = Instant.ofEpochMilli((flight.endMillis - 1L).coerceAtLeast(flight.startMillis)).atZone(zone).toLocalDate()
            var d = startD
            while (!d.isAfter(endD)) {
                if (!d.isBefore(today)) {
                    val isWork = d.dayOfWeek in workDays
                    val isNanny = d.dayOfWeek in nannyDays
                    val label = when {
                        isWork && !isNanny -> "Workday ${settings.workStartHour}:00–${settings.workEndHour}:00 (No Nanny)"
                        isWork && isNanny && settings.workEndHour > settings.nannyEndHour ->
                            "Gap ${settings.nannyEndHour}:00–${settings.workEndHour}:00 + Evening"
                        !isWork -> "Weekend Solo Coverage"
                        else -> "Evening Solo (${settings.nannyEndHour}:00+)"
                    }
                    alerts.add(
                        SoloParentAlert(
                            date = d,
                            dateFormatted = d.format(fmt),
                            flightTitle = flight.flightNumber ?: flight.title,
                            uncoveredLabel = label
                        )
                    )
                }
                d = d.plusDays(1)
            }
        }
        return alerts.distinctBy { it.date }.sortedBy { it.date }
    }

    fun detectMutualFreeWindows(
        events: List<FsEventEntity>,
        baseTimeZone: String = "Asia/Qatar"
    ): List<MutualFreeWindow> {
        val zone = runCatching { ZoneId.of(baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
        val today = LocalDate.now(zone)
        val fmt = DateTimeFormatter.ofPattern("dd MMM", Locale.US)

        val busyDates = mutableSetOf<LocalDate>()
        events.filter {
            it.category == EventCategory.WORK_BIM || it.category == EventCategory.URGENT
        }.forEach { ev ->
            val s = Instant.ofEpochMilli(ev.startMillis).atZone(zone).toLocalDate()
            val e = Instant.ofEpochMilli((ev.endMillis - 1L).coerceAtLeast(ev.startMillis)).atZone(zone).toLocalDate()
            var d = s
            while (!d.isAfter(e)) {
                busyDates.add(d)
                d = d.plusDays(1)
            }
        }

        val freeDates = mutableMapOf<LocalDate, String>()
        events.filter {
            it.category == EventCategory.OFF_REST || it.category == EventCategory.LEAVE
        }.forEach { ev ->
            val s = Instant.ofEpochMilli(ev.startMillis).atZone(zone).toLocalDate()
            val e = Instant.ofEpochMilli((ev.endMillis - 1L).coerceAtLeast(ev.startMillis)).atZone(zone).toLocalDate()
            var d = s
            while (!d.isAfter(e)) {
                if (!d.isBefore(today) && d !in busyDates) {
                    freeDates[d] = ev.category
                }
                d = d.plusDays(1)
            }
        }

        if (freeDates.isEmpty()) return emptyList()
        val sorted = freeDates.keys.sorted()
        val windows = mutableListOf<MutualFreeWindow>()
        var runStart = sorted.first()
        var runEnd = runStart
        val types = mutableSetOf(freeDates[runStart] ?: "OFF")

        fun flush() {
            val count = (runEnd.toEpochDay() - runStart.toEpochDay()).toInt() + 1
            if (count >= 2) {
                windows.add(
                    MutualFreeWindow(
                        startDate = runStart,
                        endDate = runEnd,
                        dayCount = count,
                        rangeLabel = "${runStart.format(fmt)} – ${runEnd.format(fmt)} ($count days)",
                        summary = "${types.joinToString(" + ")} • Family Travel Window"
                    )
                )
            }
        }

        for (i in 1 until sorted.size) {
            val d = sorted[i]
            if (d == runEnd.plusDays(1)) {
                runEnd = d
                freeDates[d]?.let { types.add(it) }
            } else {
                flush()
                runStart = d
                runEnd = d
                types.clear()
                freeDates[d]?.let { types.add(it) }
            }
        }
        flush()
        return windows.sortedByDescending { it.dayCount }
    }

    /**
     * Computes free-time gap pills between timed events on a given day (08:00–22:00).
     */
    fun computeFreeGapsForDay(
        day: LocalDate,
        dayEvents: List<FsEventEntity>,
        baseTimeZone: String = "Asia/Qatar"
    ): List<FreeTimeGap> {
        val zone = runCatching { ZoneId.of(baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
        val timed = dayEvents.filter { !it.isAllDay }.sortedBy { it.startMillis }
        if (timed.isEmpty()) return emptyList()

        val dayStart = day.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val dayEnd = day.atTime(22, 0).atZone(zone).toInstant().toEpochMilli()
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

        val gaps = mutableListOf<FreeTimeGap>()
        var cursor = dayStart
        for (ev in timed) {
            val s = ev.startMillis.coerceIn(dayStart, dayEnd)
            val e = ev.endMillis.coerceIn(dayStart, dayEnd)
            val diffMin = (s - cursor) / 60_000L
            if (diffMin >= 45) {
                gaps.add(
                    FreeTimeGap(
                        startLabel = Instant.ofEpochMilli(cursor).atZone(zone).format(timeFmt),
                        endLabel = Instant.ofEpochMilli(s).atZone(zone).format(timeFmt),
                        durationLabel = formatDuration(diffMin)
                    )
                )
            }
            if (e > cursor) cursor = e
        }
        val tailMin = (dayEnd - cursor) / 60_000L
        if (tailMin >= 60) {
            gaps.add(
                FreeTimeGap(
                    startLabel = Instant.ofEpochMilli(cursor).atZone(zone).format(timeFmt),
                    endLabel = Instant.ofEpochMilli(dayEnd).atZone(zone).format(timeFmt),
                    durationLabel = formatDuration(tailMin)
                )
            )
        }
        return gaps
    }

    private fun formatDuration(mins: Long): String {
        val h = mins / 60
        val m = mins % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m free window"
            h > 0 -> "${h}h free window"
            else -> "${m}m free window"
        }
    }

    private fun parseDays(csv: String): Set<DayOfWeek> =
        csv.split(",").mapNotNull { DAY_MAP[it.trim().uppercase(Locale.US)] }.toSet()
}
