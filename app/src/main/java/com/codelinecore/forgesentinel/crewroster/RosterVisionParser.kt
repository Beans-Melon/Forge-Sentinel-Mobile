package com.codelinecore.forgesentinel.crewroster

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Pattern
import kotlin.coroutines.resume

data class RosterParseResult(
    val year: Int,
    val monthZeroBased: Int,
    val detectedHeader: String,
    val entries: List<RosterEntryEntity>,
    val rawText: String
)

/**
 * Module 1: On-device ML Kit OCR & Roster Grid Extraction Engine.
 */
object RosterVisionParser {
    private val MONTH_MAP = mapOf(
        "JAN" to 0, "FEB" to 1, "MAR" to 2, "APR" to 3,
        "MAY" to 4, "JUN" to 5, "JUL" to 6, "AUG" to 7,
        "SEP" to 8, "OCT" to 9, "NOV" to 10, "DEC" to 11
    )
    private val HEADER_MONTH_YEAR = Pattern.compile("\\b(JAN|FEB|MAR|APR|MAY|JUN|JUL|AUG|SEP|OCT|NOV|DEC)[A-Z]*\\s+(20\\d{2})\\b")
    private val FLIGHT_NUM_PATTERN = Pattern.compile("\\b(?:QR\\s*)?(\\d{3,4})[A-Z]?\\b")
    private val DAY_LEADING_PATTERN = Pattern.compile("^\\s*(\\d{1,2})\\b(.*)")

    suspend fun parseFromImageUri(
        context: Context,
        imageUri: Uri,
        config: HouseholdConfigEntity
    ): RosterParseResult {
        val rawText = runMlKitOcr(context, imageUri)
        return parseFromText(rawText, config)
    }

    private suspend fun runMlKitOcr(context: Context, uri: Uri): String {
        return suspendCancellableCoroutine { cont ->
            try {
                val image = InputImage.fromFilePath(context, uri)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        cont.resume(visionText.text.orEmpty())
                    }
                    .addOnFailureListener {
                        cont.resume("")
                    }
            } catch (_: Exception) {
                cont.resume("")
            }
        }
    }

    fun parseFromText(rawText: String, config: HouseholdConfigEntity): RosterParseResult {
        val now = Calendar.getInstance(TimeZone.getTimeZone(config.baseTimeZone))
        var year = now.get(Calendar.YEAR)
        var month = now.get(Calendar.MONTH)
        var header = "${monthAbbr(month)} $year LOCAL"

        val upper = rawText.uppercase(Locale.US)
        val hm = HEADER_MONTH_YEAR.matcher(upper)
        if (hm.find()) {
            MONTH_MAP[hm.group(1)]?.let { month = it }
            hm.group(2)?.toIntOrNull()?.let { year = it }
            header = "${hm.group(1)} $year LOCAL"
        }

        val tz = TimeZone.getTimeZone(config.baseTimeZone)
        val maxDay = Calendar.getInstance(tz).apply { set(year, month, 1) }
            .getActualMaximum(Calendar.DAY_OF_MONTH)

        // Parse day -> duty token mapping from OCR lines
        val dayDuties = linkedMapOf<Int, ParsedDayDuty>()
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var currentDay = -1

        for (line in lines) {
            val up = line.uppercase(Locale.US)
            val dm = DAY_LEADING_PATTERN.matcher(up)
            var remainder = up
            if (dm.find()) {
                val d = dm.group(1)?.toIntOrNull() ?: -1
                if (d in 1..maxDay) {
                    currentDay = d
                    remainder = dm.group(2).orEmpty().trim()
                }
            }
            if (currentDay !in 1..maxDay) continue
            val duty = classifyToken(remainder.ifEmpty { up }, config.airlinePrefix)
            if (duty != null) {
                dayDuties[currentDay] = duty
            }
        }

        // Merge contiguous identical duties into multi-day spans
        val entries = mutableListOf<RosterEntryEntity>()
        val sortedDays = dayDuties.keys.sorted()
        var idx = 0
        while (idx < sortedDays.size) {
            val startDay = sortedDays[idx]
            val first = dayDuties[startDay]!!
            var endDay = startDay
            var nextIdx = idx + 1
            while (nextIdx < sortedDays.size && sortedDays[nextIdx] == endDay + 1) {
                val cand = dayDuties[sortedDays[nextIdx]]!!
                val sameSpan = cand.dutyType == first.dutyType &&
                    cand.destinationIata == first.destinationIata &&
                    (first.dutyType != DutyType.FLIGHT || cand.flightNumber == null || cand.flightNumber == first.flightNumber)
                if (sameSpan) {
                    endDay = sortedDays[nextIdx]
                    nextIdx++
                } else break
            }

            val startMs = dayStartMillis(year, month, startDay, tz)
            val endMs = dayStartMillis(year, month, endDay, tz) + 86_400_000L
            val codeKey = first.destinationIata ?: first.dutyType
            val dedupe = String.format(Locale.US, "%04d-%02d-%02d-%s", year, month + 1, startDay, codeKey)
            val title = when (first.dutyType) {
                DutyType.FLIGHT -> "${first.destinationCity ?: first.destinationIata ?: "Flight"}"
                DutyType.STANDBY -> "Standby (PSBY)"
                DutyType.LEAVE -> "Annual Leave (LVE)"
                DutyType.REST -> "Rest Day"
                else -> "Day Off"
            }

            entries.add(
                RosterEntryEntity(
                    rosterDedupeId = dedupe,
                    crewLabel = config.crewName,
                    dutyType = first.dutyType,
                    title = title,
                    flightNumber = first.flightNumber,
                    originIata = config.baseIata,
                    destinationIata = first.destinationIata,
                    destinationCity = first.destinationCity,
                    startMillis = startMs,
                    endMillis = endMs,
                    isAllDay = true,
                    emojiPrefix = CalendarEmojiMapper.prefixForDuty(first.dutyType, first.destinationIata),
                    includeInSync = first.dutyType != DutyType.OFF && first.dutyType != DutyType.REST
                )
            )
            idx = nextIdx
        }

        return RosterParseResult(year, month, header, entries, rawText)
    }

    private data class ParsedDayDuty(
        val dutyType: String,
        val destinationIata: String? = null,
        val destinationCity: String? = null,
        val flightNumber: String? = null
    )

    private fun classifyToken(text: String, airlinePrefix: String): ParsedDayDuty? {
        if (text.contains("PSBY") || text.contains("SBY") || text.contains("STANDBY")) {
            return ParsedDayDuty(DutyType.STANDBY)
        }
        if (text.contains("LVE") || text.contains("LEAVE") || text.contains("VACATION")) {
            return ParsedDayDuty(DutyType.LEAVE)
        }
        if (text.contains("REST")) {
            return ParsedDayDuty(DutyType.REST)
        }
        if (text == "OFF" || text.contains(" OFF") || text.startsWith("OFF ")) {
            return ParsedDayDuty(DutyType.OFF)
        }

        // Check known airports / city names
        val words = text.split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        var matchedAirport: AirportMeta? = null
        for (w in words) {
            if (w == "DOH") continue
            val resolved = CalendarEmojiMapper.resolveAirport(w)
            if (resolved != null) {
                matchedAirport = resolved
                break
            }
        }
        if (matchedAirport == null) {
            matchedAirport = CalendarEmojiMapper.resolveAirport(text)?.takeIf { it.iata != "DOH" }
        }

        val fm = FLIGHT_NUM_PATTERN.matcher(text)
        val flightNum = if (fm.find()) "$airlinePrefix ${fm.group(1)}" else null

        if (matchedAirport != null || flightNum != null) {
            return ParsedDayDuty(
                dutyType = DutyType.FLIGHT,
                destinationIata = matchedAirport?.iata,
                destinationCity = matchedAirport?.city,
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
