package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import androidx.compose.ui.graphics.Color
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Shared calendar month grid layout & multi-day spanning lane-packing engine.
 * Used by both the in-app Compose [MonthGridView] and the Home Screen [FsCalendarGlanceWidget]
 * so both render identical continuous multi-day spanning event bars and stacked daily pills.
 */
object CalendarMonthLayout {

    /**
     * Week starts on Saturday (S S M T W T F) matching Qatar / GCC & user's calendar layout.
     */
    val WEEK_START: DayOfWeek = DayOfWeek.SATURDAY
    val WEEKDAY_LETTERS: List<String> = listOf("S", "S", "M", "T", "W", "T", "F")

    data class PlacedEventSpan(
        val event: FsEventEntity,
        val startCol: Int,        // 0..6
        val endCol: Int,          // 0..6
        val lane: Int,            // 0..N
        val continuesLeft: Boolean,
        val continuesRight: Boolean,
        val pillColorArgb: Int,
        val textColorArgb: Int,
        val displayLabel: String
    ) {
        val spanCols: Int get() = endCol - startCol + 1
    }

    data class WeekRowLayout(
        val weekStart: LocalDate,
        val days: List<LocalDate>,            // Always 7 days
        val spans: List<PlacedEventSpan>,     // All packed spans (filter by lane < maxLanes when drawing)
        val totalEventsPerCol: IntArray       // Total events touching each column (for +N overflow)
    )

    data class MonthGridData(
        val yearMonth: YearMonth,
        val weeks: List<WeekRowLayout>        // 5 or 6 weeks dynamically
    )

    fun buildMonthGrid(
        yearMonth: YearMonth,
        events: List<FsEventEntity>,
        zone: ZoneId
    ): MonthGridData {
        val firstOfMonth = yearMonth.atDay(1)
        val lastOfMonth = yearMonth.atEndOfMonth()

        // Distance from Saturday (SAT=0, SUN=1, MON=2, TUE=3, WED=4, THU=5, FRI=6)
        val leadingOffset = ((firstOfMonth.dayOfWeek.value - WEEK_START.value) + 7) % 7
        val gridStart = firstOfMonth.minusDays(leadingOffset.toLong())

        val totalDaysToCover = ChronoUnit.DAYS.between(gridStart, lastOfMonth).toInt() + 1
        val weekCount = if (totalDaysToCover <= 35) 5 else 6

        // Precompute local start/end dates for every event
        data class DatedEvent(
            val event: FsEventEntity,
            val startDate: LocalDate,
            val endDate: LocalDate,
            val durationDays: Int
        )

        val gridEnd = gridStart.plusDays((weekCount * 7 - 1).toLong())
        val datedEvents = events.mapNotNull { ev ->
            // External CalendarContract all-day events are stored in UTC midnight
            val evZone = if (ev.isAllDay && ev.isFromExternalCalendar) java.time.ZoneOffset.UTC else zone
            val startD = Instant.ofEpochMilli(ev.startMillis).atZone(evZone).toLocalDate()
            // For all-day events ending at midnight of next day, subtract 1ms so end date is inclusive
            val safeEndMs = (ev.endMillis - 1L).coerceAtLeast(ev.startMillis)
            val endD = Instant.ofEpochMilli(safeEndMs).atZone(evZone).toLocalDate()
            if (endD.isBefore(gridStart) || startD.isAfter(gridEnd)) {
                null
            } else {
                val dur = ChronoUnit.DAYS.between(startD, endD).toInt().coerceAtLeast(0) + 1
                DatedEvent(ev, startD, endD, dur)
            }
        }

        val weeks = ArrayList<WeekRowLayout>(weekCount)
        for (w in 0 until weekCount) {
            val wStart = gridStart.plusDays((w * 7).toLong())
            val wEnd = wStart.plusDays(6)
            val days = (0 until 7).map { wStart.plusDays(it.toLong()) }
            val counts = IntArray(7)

            val overlapping = datedEvents.filter { !it.endDate.isBefore(wStart) && !it.startDate.isAfter(wEnd) }
                .sortedWith(
                    compareByDescending<DatedEvent> {
                        // Longer spans in this week go on top lanes first
                        val s = ChronoUnit.DAYS.between(wStart, it.startDate).toInt().coerceIn(0, 6)
                        val e = ChronoUnit.DAYS.between(wStart, it.endDate).toInt().coerceIn(0, 6)
                        e - s + 1
                    }
                        .thenByDescending { it.durationDays }
                        .thenByDescending { it.event.isAllDay }
                        .thenBy { it.event.startMillis }
                )

            // Lane occupancy matrix: list of BooleanArray(7)
            val laneOccupied = ArrayList<BooleanArray>()
            val placed = ArrayList<PlacedEventSpan>(overlapping.size)

            for (de in overlapping) {
                val sCol = ChronoUnit.DAYS.between(wStart, de.startDate).toInt().coerceIn(0, 6)
                val eCol = ChronoUnit.DAYS.between(wStart, de.endDate).toInt().coerceIn(0, 6)
                for (c in sCol..eCol) counts[c]++

                var assignedLane = -1
                for (laneIdx in laneOccupied.indices) {
                    val row = laneOccupied[laneIdx]
                    var free = true
                    for (c in sCol..eCol) {
                        if (row[c]) {
                            free = false
                            break
                        }
                    }
                    if (free) {
                        assignedLane = laneIdx
                        break
                    }
                }
                if (assignedLane == -1) {
                    assignedLane = laneOccupied.size
                    laneOccupied.add(BooleanArray(7))
                }
                for (c in sCol..eCol) {
                    laneOccupied[assignedLane][c] = true
                }

                val (bgArgb, fgArgb) = pillColorsForEvent(de.event)
                val prefix = de.event.emojiPrefix.trim()
                val title = de.event.title.trim()
                val label = when {
                    prefix.isNotEmpty() && !title.startsWith(prefix) -> "$prefix $title"
                    else -> title
                }

                placed.add(
                    PlacedEventSpan(
                        event = de.event,
                        startCol = sCol,
                        endCol = eCol,
                        lane = assignedLane,
                        continuesLeft = de.startDate.isBefore(wStart),
                        continuesRight = de.endDate.isAfter(wEnd),
                        pillColorArgb = bgArgb,
                        textColorArgb = fgArgb,
                        displayLabel = label
                    )
                )
            }

            weeks.add(
                WeekRowLayout(
                    weekStart = wStart,
                    days = days,
                    spans = placed,
                    totalEventsPerCol = counts
                )
            )
        }

        return MonthGridData(yearMonth = yearMonth, weeks = weeks)
    }

    /**
     * Returns high-contrast solid pill (backgroundArgb, textArgb) matching the reference screenshot's
     * crisp Google-Calendar-Dark color coding tuned to Forge Sentinel's obsidian canvas.
     */
    fun pillColorsForEvent(ev: FsEventEntity): Pair<Int, Int> {
        val white = 0xFFFFFFFF.toInt()
        val darkInk = 0xFF0B0D10.toInt()
        val tLower = ev.title.lowercase()

        return when {
            ev.category == EventCategory.LEAVE || tLower.contains("leave") || tLower.contains("lve") ->
                0xFF2E8B57.toInt() to white // Rich Emerald Green (Vince Official Leave / Kamille Annual Leave)
            ev.category == EventCategory.FLIGHT -> {
                // Distinguish flights subtly by destination/hash while staying in crisp aviation blue/indigo
                if (tLower.contains("bangkok") || tLower.contains("bkk") || tLower.contains("flight c")) {
                    0xFF6366B5.toInt() to white // Aviation Periwinkle/Indigo
                } else {
                    0xFF3A8DDE.toInt() to white // Aviation Sky Blue
                }
            }
            ev.category == EventCategory.STANDBY || tLower.contains("standby") || tLower.contains("psby") ->
                0xFF3A8DDE.toInt() to white // Standby Blue
            ev.category == EventCategory.BIRTHDAY || tLower.contains("birthday") ->
                0xFF3D9A6B.toInt() to white // Fresh Mint/Green Birthday pill
            ev.category == EventCategory.URGENT ->
                0xFFD9532F.toInt() to white // Crimson/Coral Urgent
            ev.category == EventCategory.WORK_BIM ->
                0xFFD4A037.toInt() to darkInk // Warm Amber/Gold
            ev.category == EventCategory.FAMILY ->
                0xFFB24592.toInt() to white // Vibrant Berry/Magenta for family outings
            ev.category == EventCategory.OFF_REST ->
                0xFF475569.toInt() to white // Slate Muted
            else -> {
                // Personal / general events: deterministic crisp palette
                val palette = intArrayOf(
                    0xFF4A90D9.toInt(), // Sky Blue
                    0xFF3D9A6B.toInt(), // Emerald
                    0xFF7B61FF.toInt(), // Violet
                    0xFFD4A037.toInt(), // Amber
                    0xFFD9532F.toInt(), // Coral
                    0xFFB24592.toInt()  // Magenta
                )
                val idx = (ev.title.hashCode() and 0x7FFFFFFF) % palette.size
                val bg = palette[idx]
                bg to if (bg == 0xFFD4A037.toInt()) darkInk else white
            }
        }
    }

    fun composeColor(argb: Int): Color = Color(argb)
}
