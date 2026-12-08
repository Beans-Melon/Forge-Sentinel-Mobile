package com.codelinecore.forgesentinel.fscalendar.domain.parser

import android.content.Context
import android.net.Uri
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern
import kotlin.coroutines.resume

enum class SmartImportType {
    MONTHLY_ROSTER_GRID,
    SINGLE_BOOKING_OR_POSTER
}

data class SmartImportResult(
    val importType: SmartImportType,
    val detectedHeader: String,
    val events: List<FsEventEntity>,
    val rawText: String,
    val sourceImageUri: Uri? = null
)

/**
 * Universal Vision Parser:
 * - Type A: Monthly Crew/Work Roster Grid (e.g. DEC 2026 LOCAL with JED 1182C, WASHINGTON 707C, PSBY, OFF, LVE)
 * - Type B: Single Booking / Ticket / Poster (flight e-ticket, Disneyland pass, appointment card)
 */
object SmartImageEventParser {

    private val MONTH_MAP = mapOf(
        "JAN" to 0, "FEB" to 1, "MAR" to 2, "APR" to 3,
        "MAY" to 4, "JUN" to 5, "JUL" to 6, "AUG" to 7,
        "SEP" to 8, "OCT" to 9, "NOV" to 10, "DEC" to 11
    )
    private val HEADER_MONTH_YEAR = Pattern.compile("\\b(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)[A-Z]*\\s+(20\\d{2})\\b")
    private val FLIGHT_NUM_PATTERN = Pattern.compile("\\b(?:[A-Z]{2}\\s*)?(\\d{3,4})[A-Z]?\\b")
    private val DAY_LEADING_PATTERN = Pattern.compile("^\\s*(\\d{1,2})\\b(.*)")
    private val PNR_PATTERN = Pattern.compile("\\b(?:BOOKING|REF|PNR|CONF(?:IRMATION)?|CODE)[:#\\s]+([A-Z0-9]{5,8})\\b")
    private val FULL_DATE_PATTERN = Pattern.compile("\\b(\\d{1,2})\\s+(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)[A-Z]*(?:\\s+(20\\d{2}))?\\b")

    suspend fun parseImageUri(
        context: Context,
        imageUri: Uri,
        settings: CalendarSettingsEntity
    ): SmartImportResult {
        val rawText = runMlKitOcr(context, imageUri)
        return parseRawText(rawText, settings, imageUri)
    }

    private suspend fun runMlKitOcr(context: Context, uri: Uri): String {
        return suspendCancellableCoroutine { cont ->
            try {
                val image = InputImage.fromFilePath(context, uri)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                recognizer.process(image)
                    .addOnSuccessListener { visionText -> cont.resume(visionText.text.orEmpty()) }
                    .addOnFailureListener { cont.resume("") }
            } catch (_: Exception) {
                cont.resume("")
            }
        }
    }

    fun parseRawText(
        rawText: String,
        settings: CalendarSettingsEntity,
        sourceImageUri: Uri? = null
    ): SmartImportResult {
        val upper = rawText.uppercase(Locale.US)
        val rosterHits = listOf("PSBY", "LVE", "OFF", "REST", "LOCAL", "ROSTER").count { upper.contains(it) }
        val dayLineCount = rawText.lines().count { DAY_LEADING_PATTERN.matcher(it.trim()).matches() }

        return if (rosterHits >= 2 || dayLineCount >= 3) {
            parseMonthlyRosterGrid(rawText, settings, sourceImageUri)
        } else {
            parseSingleBookingOrPoster(rawText, settings, sourceImageUri)
        }
    }

    private fun parseMonthlyRosterGrid(
        rawText: String,
        settings: CalendarSettingsEntity,
        sourceImageUri: Uri?
    ): SmartImportResult {
        val tz = TimeZone.getTimeZone(settings.baseTimeZone)
        val now = Calendar.getInstance(tz)
        var year = now.get(Calendar.YEAR)
        var monthZero = now.get(Calendar.MONTH)

        val upper = rawText.uppercase(Locale.US)
        val hm = HEADER_MONTH_YEAR.matcher(upper)
        if (hm.find()) {
            monthZero = MONTH_MAP[hm.group(1)] ?: monthZero
            year = hm.group(2)?.toIntOrNull() ?: year
        }

        val dayTokens = linkedMapOf<Int, ParsedDay>()
        for (line in rawText.lines()) {
            val clean = line.trim().uppercase(Locale.US)
            if (clean.isBlank()) continue
            val dm = DAY_LEADING_PATTERN.matcher(clean)
            if (dm.find()) {
                val day = dm.group(1)?.toIntOrNull() ?: continue
                if (day in 1..31) {
                    val rest = dm.group(2)?.trim().orEmpty()
                    val parsed = classifyRosterToken(rest, settings.airlinePrefix)
                    if (parsed != null) dayTokens[day] = parsed
                }
            }
        }

        val events = mutableListOf<FsEventEntity>()
        val sortedDays = dayTokens.keys.sorted()
        var idx = 0
        while (idx < sortedDays.size) {
            val startDay = sortedDays[idx]
            val first = dayTokens[startDay] ?: break
            var endDay = startDay
            var j = idx + 1
            while (j < sortedDays.size) {
                val nextDay = sortedDays[j]
                val next = dayTokens[nextDay]
                if (nextDay == endDay + 1 && next != null && next.sameSpanAs(first)) {
                    endDay = nextDay
                    j++
                } else {
                    break
                }
            }

            val startMs = dayStartMillis(year, monthZero, startDay, tz)
            val endMs = dayStartMillis(year, monthZero, endDay, tz) + 86_400_000L
            val codeTag = first.destinationIata ?: first.category
            val dedupeKey = String.format(Locale.US, "%04d-%02d-%02d-%s", year, monthZero + 1, startDay, codeTag)

            val emoji = CalendarEmojiMapper.defaultEmojiForCategory(first.category, first.destinationIata)
            val title = when (first.category) {
                EventCategory.FLIGHT -> {
                    val city = first.destinationCity ?: first.destinationIata ?: "Flight"
                    val iata = first.destinationIata?.let { " ($it)" } ?: ""
                    val flt = first.flightNumber?.let { " - $it" } ?: ""
                    "${settings.personLabel} Flight: $city$iata$flt"
                }
                EventCategory.STANDBY -> "${settings.personLabel} Standby (PSBY)"
                EventCategory.LEAVE -> "${settings.personLabel} Annual Leave (LVE)"
                EventCategory.OFF_REST -> "${settings.personLabel} OFF"
                else -> "${settings.personLabel} ${first.category}"
            }

            events.add(
                FsEventEntity(
                    dedupeKey = dedupeKey,
                    title = title,
                    location = first.destinationIata?.let { "${settings.baseIata} → $it" } ?: settings.baseIata,
                    category = first.category,
                    emojiPrefix = emoji,
                    startMillis = startMs,
                    endMillis = endMs,
                    isAllDay = true,
                    personLabel = settings.personLabel,
                    flightNumber = first.flightNumber,
                    originIata = settings.baseIata,
                    destinationIata = first.destinationIata,
                    destinationCity = first.destinationCity,
                    calendarLayerName = settings.defaultTargetCalendarName
                )
            )
            idx = j
        }

        val header = "${monthAbbr(monthZero)} $year • Roster Grid"
        return SmartImportResult(
            importType = SmartImportType.MONTHLY_ROSTER_GRID,
            detectedHeader = header,
            events = events,
            rawText = rawText,
            sourceImageUri = sourceImageUri
        )
    }

    private fun parseSingleBookingOrPoster(
        rawText: String,
        settings: CalendarSettingsEntity,
        sourceImageUri: Uri?
    ): SmartImportResult {
        val tz = TimeZone.getTimeZone(settings.baseTimeZone)
        val upper = rawText.uppercase(Locale.US)
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }

        val pnrMatcher = PNR_PATTERN.matcher(upper)
        val confirmationCode = if (pnrMatcher.find()) pnrMatcher.group(1) else null

        val dateMatcher = FULL_DATE_PATTERN.matcher(upper)
        val cal = Calendar.getInstance(tz)
        var hasExplicitDate = false
        if (dateMatcher.find()) {
            val d = dateMatcher.group(1)?.toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)
            val m = MONTH_MAP[dateMatcher.group(2)] ?: cal.get(Calendar.MONTH)
            val y = dateMatcher.group(3)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
            cal.set(y, m, d, 10, 0, 0)
            hasExplicitDate = true
        }

        // Check for airport / flight booking
        var airport: AirportMeta? = null
        val words = upper.split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        for (w in words) {
            if (w == settings.baseIata) continue
            val resolved = CalendarEmojiMapper.resolveAirport(w)
            if (resolved != null) {
                airport = resolved
                break
            }
        }
        val fltMatcher = FLIGHT_NUM_PATTERN.matcher(upper)
        val flightNum = if (airport != null && fltMatcher.find()) "${settings.airlinePrefix} ${fltMatcher.group(1)}" else null

        val firstTitleLine = lines.firstOrNull { it.length in 4..60 } ?: "Imported Event"
        val (inferredEmoji, inferredCat) = if (airport != null && flightNum != null) {
            CalendarEmojiMapper.defaultEmojiForCategory(EventCategory.FLIGHT, airport.iata) to EventCategory.FLIGHT
        } else {
            CalendarEmojiMapper.inferEmojiAndCategory(rawText)
        }

        val nlpTime = NaturalLanguageEventParser.parse(rawText, settings.baseTimeZone)
        val startMs = if (hasExplicitDate) cal.timeInMillis else nlpTime.startMillis
        val endMs = if (hasExplicitDate) startMs + 7_200_000L else nlpTime.endMillis

        val title = if (airport != null && flightNum != null) {
            "Flight to ${airport.city} (${airport.iata}) - $flightNum"
        } else {
            firstTitleLine
        }

        val event = FsEventEntity(
            title = title,
            description = buildString {
                if (!confirmationCode.isNullOrBlank()) append("Confirmation: $confirmationCode\n")
                append(rawText.take(300))
            }.trim(),
            location = airport?.let { "${it.city} (${it.iata})" } ?: nlpTime.location,
            category = inferredCat,
            emojiPrefix = inferredEmoji,
            startMillis = startMs,
            endMillis = endMs,
            isAllDay = !hasExplicitDate && nlpTime.isAllDay,
            confirmationCode = confirmationCode,
            flightNumber = flightNum,
            originIata = settings.baseIata,
            destinationIata = airport?.iata,
            destinationCity = airport?.city,
            calendarLayerName = settings.defaultTargetCalendarName
        )

        return SmartImportResult(
            importType = SmartImportType.SINGLE_BOOKING_OR_POSTER,
            detectedHeader = if (confirmationCode != null) "Booking ($confirmationCode)" else "Ticket / Event Poster",
            events = listOf(event),
            rawText = rawText,
            sourceImageUri = sourceImageUri
        )
    }

    private data class ParsedDay(
        val category: String,
        val destinationIata: String? = null,
        val destinationCity: String? = null,
        val flightNumber: String? = null
    ) {
        fun sameSpanAs(other: ParsedDay): Boolean =
            category == other.category && destinationIata == other.destinationIata && flightNumber == other.flightNumber
    }

    private fun classifyRosterToken(text: String, airlinePrefix: String): ParsedDay? {
        if (text.isBlank()) return null
        if (text.contains("PSBY") || text.contains("SBY") || text.contains("STANDBY")) return ParsedDay(EventCategory.STANDBY)
        if (text.contains("LVE") || text.contains("LEAVE") || text.contains("VACATION")) return ParsedDay(EventCategory.LEAVE)
        if (text == "OFF" || text.contains(" OFF") || text.startsWith("OFF ") || text.contains("REST")) return ParsedDay(EventCategory.OFF_REST)

        val words = text.split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        var matched: AirportMeta? = null
        for (w in words) {
            if (w == "DOH") continue
            val resolved = CalendarEmojiMapper.resolveAirport(w)
            if (resolved != null) {
                matched = resolved
                break
            }
        }
        if (matched == null) {
            matched = CalendarEmojiMapper.resolveAirport(text)?.takeIf { it.iata != "DOH" }
        }
        val fm = FLIGHT_NUM_PATTERN.matcher(text)
        val flightNum = if (fm.find()) "$airlinePrefix ${fm.group(1)}" else null

        if (matched != null || flightNum != null) {
            return ParsedDay(
                category = EventCategory.FLIGHT,
                destinationIata = matched?.iata,
                destinationCity = matched?.city,
                flightNumber = flightNum
            )
        }
        return null
    }

    private fun dayStartMillis(year: Int, monthZero: Int, day: Int, tz: TimeZone): Long {
        return Calendar.getInstance(tz).apply {
            set(year, monthZero, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun monthAbbr(monthZero: Int): String =
        MONTH_MAP.entries.firstOrNull { it.value == monthZero }?.key ?: "JAN"
}
