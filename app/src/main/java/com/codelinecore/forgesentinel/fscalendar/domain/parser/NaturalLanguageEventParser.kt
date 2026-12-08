package com.codelinecore.forgesentinel.fscalendar.domain.parser

import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.regex.Pattern

data class ParsedQuickEvent(
    val title: String,
    val location: String,
    val emoji: String,
    val category: String,
    val startMillis: Long,
    val endMillis: Long,
    val isAllDay: Boolean
)

/**
 * Natural Language Quick-Add Parser:
 * e.g. "Pickleball at Papaya Club Friday 7pm-9pm 🏓"
 *      "BIM Review at Office tomorrow 10:30am-12pm"
 */
object NaturalLanguageEventParser {

    private val TIME_RANGE_REGEX = Pattern.compile(
        "\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\s*(?:-|to|–)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\b",
        Pattern.CASE_INSENSITIVE
    )
    private val SINGLE_TIME_REGEX = Pattern.compile(
        "\\b(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)\\b",
        Pattern.CASE_INSENSITIVE
    )
    private val LOCATION_REGEX = Pattern.compile(
        "\\bat\\s+([A-Za-z0-9 &'.-]+?)(?=\\s+(?:today|tomorrow|mon|tue|wed|thu|fri|sat|sun|\\d{1,2}(?::\\d{2})?\\s*(?:am|pm))|$)",
        Pattern.CASE_INSENSITIVE
    )
    private val WEEKDAYS = mapOf(
        "monday" to DayOfWeek.MONDAY, "mon" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY, "tue" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY, "wed" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "thu" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY, "fri" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY, "sat" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY, "sun" to DayOfWeek.SUNDAY
    )

    fun parse(input: String, baseTimeZone: String = "Asia/Qatar"): ParsedQuickEvent {
        val zone = runCatching { ZoneId.of(baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
        val today = LocalDate.now(zone)
        var working = input.trim()

        // Extract any explicit leading/trailing emoji
        val explicitEmoji = extractEmoji(working)
        if (explicitEmoji != null) {
            working = working.replace(explicitEmoji, "").trim()
        }

        // Resolve target date
        var targetDate = today
        val low = working.lowercase(Locale.US)
        when {
            low.contains("tomorrow") -> {
                targetDate = today.plusDays(1)
                working = working.replace(Regex("(?i)\\btomorrow\\b"), "").trim()
            }
            low.contains("today") -> {
                targetDate = today
                working = working.replace(Regex("(?i)\\btoday\\b"), "").trim()
            }
            else -> {
                for ((word, dow) in WEEKDAYS) {
                    val rx = Regex("(?i)\\b$word\\b")
                    if (rx.containsMatchIn(working)) {
                        targetDate = today.with(TemporalAdjusters.nextOrSame(dow))
                        working = working.replace(rx, "").trim()
                        break
                    }
                }
            }
        }

        // Extract time range or single time
        var startTime: LocalTime? = null
        var endTime: LocalTime? = null
        var isAllDay = true

        val rangeMatcher = TIME_RANGE_REGEX.matcher(working)
        if (rangeMatcher.find()) {
            val h1 = rangeMatcher.group(1)?.toIntOrNull() ?: 9
            val m1 = rangeMatcher.group(2)?.toIntOrNull() ?: 0
            val ap1 = rangeMatcher.group(3)?.lowercase(Locale.US)
            val h2 = rangeMatcher.group(4)?.toIntOrNull() ?: (h1 + 1)
            val m2 = rangeMatcher.group(5)?.toIntOrNull() ?: 0
            val ap2 = rangeMatcher.group(6)?.lowercase(Locale.US) ?: ap1

            startTime = LocalTime.of(to24Hour(h1, ap1 ?: ap2), m1.coerceIn(0, 59))
            endTime = LocalTime.of(to24Hour(h2, ap2), m2.coerceIn(0, 59))
            isAllDay = false
            working = working.removeRange(rangeMatcher.start(), rangeMatcher.end()).trim()
        } else {
            val singleMatcher = SINGLE_TIME_REGEX.matcher(working)
            if (singleMatcher.find()) {
                val h1 = singleMatcher.group(1)?.toIntOrNull() ?: 9
                val m1 = singleMatcher.group(2)?.toIntOrNull() ?: 0
                val ap1 = singleMatcher.group(3)?.lowercase(Locale.US)
                startTime = LocalTime.of(to24Hour(h1, ap1), m1.coerceIn(0, 59))
                endTime = startTime.plusHours(1)
                isAllDay = false
                working = working.removeRange(singleMatcher.start(), singleMatcher.end()).trim()
            }
        }

        // Extract location ("at Papaya Club")
        var location = ""
        val locMatcher = LOCATION_REGEX.matcher(working)
        if (locMatcher.find()) {
            location = locMatcher.group(1)?.trim().orEmpty()
            working = working.removeRange(locMatcher.start(), locMatcher.end()).trim()
        }

        val cleanTitle = working.replace(Regex("\\s+"), " ").trim().ifBlank { input.trim() }
        val (inferredEmoji, category) = CalendarEmojiMapper.inferEmojiAndCategory("$cleanTitle $location")

        val startMillis = if (isAllDay || startTime == null) {
            targetDate.atStartOfDay(zone).toInstant().toEpochMilli()
        } else {
            targetDate.atTime(startTime).atZone(zone).toInstant().toEpochMilli()
        }
        val endMillis = if (isAllDay || endTime == null) {
            targetDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        } else {
            val endDate = if (endTime.isBefore(startTime)) targetDate.plusDays(1) else targetDate
            endDate.atTime(endTime).atZone(zone).toInstant().toEpochMilli()
        }

        return ParsedQuickEvent(
            title = cleanTitle,
            location = location,
            emoji = explicitEmoji ?: inferredEmoji,
            category = category,
            startMillis = startMillis,
            endMillis = endMillis,
            isAllDay = isAllDay
        )
    }

    fun toEntity(parsed: ParsedQuickEvent): FsEventEntity {
        return FsEventEntity(
            title = parsed.title,
            location = parsed.location,
            emojiPrefix = parsed.emoji,
            category = parsed.category,
            startMillis = parsed.startMillis,
            endMillis = parsed.endMillis,
            isAllDay = parsed.isAllDay
        )
    }

    private fun to24Hour(hour: Int, ampm: String?): Int {
        val h = hour.coerceIn(0, 23)
        return when (ampm) {
            "pm" -> if (h < 12) h + 12 else h
            "am" -> if (h == 12) 0 else h
            else -> h
        }
    }

    private fun extractEmoji(text: String): String? {
        val it = text.codePoints().toArray()
        for (cp in it) {
            if (cp >= 0x1F300) {
                return String(Character.toChars(cp))
            }
        }
        return null
    }
}
