package com.codelinecore.forgesentinel.crewroster

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class SoloParentWindow(
    val date: LocalDate,
    val dateFormatted: String,
    val flightTitle: String,
    val flightNumber: String?,
    val uncoveredWindowLabel: String,
    val badge: String = "🟡👨‍👧"
)

object ChildcareCoverageEngine {

    private val DAY_MAP = mapOf(
        "SUN" to DayOfWeek.SUNDAY,
        "MON" to DayOfWeek.MONDAY,
        "TUE" to DayOfWeek.TUESDAY,
        "WED" to DayOfWeek.WEDNESDAY,
        "THU" to DayOfWeek.THURSDAY,
        "FRI" to DayOfWeek.FRIDAY,
        "SAT" to DayOfWeek.SATURDAY
    )

    fun computeSoloParentWindows(
        entries: List<RosterEntryEntity>,
        config: HouseholdConfigEntity
    ): List<SoloParentWindow> {
        val zone = runCatching { ZoneId.of(config.baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
        val workDays = parseDays(config.workDaysCsv)
        val nannyDays = parseDays(config.nannyDaysCsv)
        val dateFmt = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US)
        val today = LocalDate.now(zone)

        val windows = mutableListOf<SoloParentWindow>()
        val awayFlights = entries.filter {
            it.dutyType == DutyType.FLIGHT && it.endMillis >= System.currentTimeMillis() - 86_400_000L
        }

        for (flight in awayFlights) {
            val startDate = Instant.ofEpochMilli(flight.startMillis).atZone(zone).toLocalDate()
            val endDate = Instant.ofEpochMilli((flight.endMillis - 1L).coerceAtLeast(flight.startMillis))
                .atZone(zone).toLocalDate()

            var cursor = startDate
            while (!cursor.isAfter(endDate)) {
                if (!cursor.isBefore(today)) {
                    val dow = cursor.dayOfWeek
                    val isWorkDay = dow in workDays
                    val isNannyDay = dow in nannyDays

                    val uncovered = when {
                        isWorkDay && !isNannyDay ->
                            String.format(Locale.US, "Workday %02d:00–%02d:00 AST (No Nanny)", config.workStartHour, config.workEndHour)
                        isWorkDay && isNannyDay && config.workEndHour > config.nannyEndHour ->
                            String.format(Locale.US, "Gap %02d:00–%02d:00 AST + Evening", config.nannyEndHour, config.workEndHour)
                        isWorkDay && isNannyDay && config.workStartHour < config.nannyStartHour ->
                            String.format(Locale.US, "Morning gap %02d:00–%02d:00 AST", config.workStartHour, config.nannyStartHour)
                        !isWorkDay ->
                            "Weekend Solo Coverage"
                        else ->
                            "Evening Solo Coverage (${config.nannyEndHour}:00+ AST)"
                    }

                    windows.add(
                        SoloParentWindow(
                            date = cursor,
                            dateFormatted = cursor.format(dateFmt),
                            flightTitle = flight.title,
                            flightNumber = flight.flightNumber,
                            uncoveredWindowLabel = uncovered
                        )
                    )
                }
                cursor = cursor.plusDays(1)
            }
        }
        return windows.distinctBy { it.date }.sortedBy { it.date }
    }

    private fun parseDays(csv: String): Set<DayOfWeek> {
        return csv.split(",")
            .map { it.trim().uppercase(Locale.US) }
            .mapNotNull { DAY_MAP[it] }
            .toSet()
    }
}
