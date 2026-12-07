package com.codelinecore.forgesentinel.crewroster

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class FamilyTravelWindow(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val dayCount: Int,
    val dateRangeLabel: String,
    val sourceSummary: String,
    val hasCalendarConflict: Boolean,
    val badge: String = "😎"
)

object TravelWindowDetector {

    /**
     * Intersects contiguous OFF / LVE / REST blocks with the user's primary calendar
     * to surface mutual free windows of 2+ days as Family Travel Windows.
     */
    fun detectWindows(
        context: Context,
        entries: List<RosterEntryEntity>,
        baseTimeZone: String = "Asia/Qatar"
    ): List<FamilyTravelWindow> {
        val zone = runCatching { ZoneId.of(baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
        val today = LocalDate.now(zone)
        val fmt = DateTimeFormatter.ofPattern("dd MMM", Locale.US)

        // Collect all free dates from OFF / LVE / REST
        val offDates = mutableMapOf<LocalDate, String>()
        entries.filter {
            it.dutyType == DutyType.OFF || it.dutyType == DutyType.LEAVE || it.dutyType == DutyType.REST
        }.forEach { entry ->
            val start = Instant.ofEpochMilli(entry.startMillis).atZone(zone).toLocalDate()
            val end = Instant.ofEpochMilli((entry.endMillis - 1L).coerceAtLeast(entry.startMillis))
                .atZone(zone).toLocalDate()
            var d = start
            while (!d.isAfter(end)) {
                if (!d.isBefore(today)) {
                    offDates[d] = entry.dutyType
                }
                d = d.plusDays(1)
            }
        }

        if (offDates.isEmpty()) return emptyList()

        val sortedDates = offDates.keys.sorted()
        val busyDates = queryPrimaryBusyDates(context, sortedDates.first(), sortedDates.last(), zone)

        val windows = mutableListOf<FamilyTravelWindow>()
        var runStart = sortedDates.first()
        var runEnd = runStart
        val runTypes = mutableSetOf(offDates[runStart] ?: DutyType.OFF)

        fun flushRun() {
            val days = (runEnd.toEpochDay() - runStart.toEpochDay()).toInt() + 1
            if (days >= 2) {
                var conflict = false
                var cursor = runStart
                while (!cursor.isAfter(runEnd)) {
                    if (cursor in busyDates) {
                        conflict = true
                        break
                    }
                    cursor = cursor.plusDays(1)
                }
                val label = "${runStart.format(fmt)} – ${runEnd.format(fmt)} ($days days)"
                val src = runTypes.joinToString(" + ")
                windows.add(
                    FamilyTravelWindow(
                        startDate = runStart,
                        endDate = runEnd,
                        dayCount = days,
                        dateRangeLabel = label,
                        sourceSummary = if (conflict) "$src • Partial calendar busy" else "$src • Mutual free window",
                        hasCalendarConflict = conflict
                    )
                )
            }
        }

        for (i in 1 until sortedDates.size) {
            val d = sortedDates[i]
            if (d == runEnd.plusDays(1)) {
                runEnd = d
                offDates[d]?.let { runTypes.add(it) }
            } else {
                flushRun()
                runStart = d
                runEnd = d
                runTypes.clear()
                offDates[d]?.let { runTypes.add(it) }
            }
        }
        flushRun()

        return windows.sortedWith(compareBy<FamilyTravelWindow> { it.hasCalendarConflict }.thenByDescending { it.dayCount })
    }

    private fun queryPrimaryBusyDates(
        context: Context,
        start: LocalDate,
        end: LocalDate,
        zone: ZoneId
    ): Set<LocalDate> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return emptySet()
        }
        val busy = mutableSetOf<LocalDate>()
        val startMs = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startMs)
        ContentUris.appendId(uriBuilder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.DESCRIPTION
        )

        runCatching {
            context.contentResolver.query(uriBuilder.build(), projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val desc = c.getString(2) ?: ""
                    // Ignore our own synced roster blocks when checking for external conflicts
                    if (desc.contains("[FS_ROSTER_ID:")) continue
                    val begin = c.getLong(0)
                    val date = Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()
                    busy.add(date)
                }
            }
        }
        return busy
    }
}
