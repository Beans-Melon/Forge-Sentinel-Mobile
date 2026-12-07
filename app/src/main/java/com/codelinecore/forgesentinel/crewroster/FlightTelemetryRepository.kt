package com.codelinecore.forgesentinel.crewroster

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

data class LayoverClockSnapshot(
    val baseIata: String,
    val baseTimeFormatted: String,
    val baseDateFormatted: String,
    val destIata: String,
    val destCity: String,
    val destFlag: String,
    val destTimeFormatted: String,
    val destDateFormatted: String,
    val hourDiffLabel: String,
    val bestCallWindowLabel: String,
    val isGoodTimeToCallNow: Boolean
)

data class TelemetryUpdateResult(
    val updatedEntry: RosterEntryEntity,
    val liveFetched: Boolean,
    val message: String
)

class FlightTelemetryRepository(private val context: Context) {

    private val dao = CrewRosterDatabase.getInstance(context).crewRosterDao()

    suspend fun enrichFlight(entry: RosterEntryEntity): TelemetryUpdateResult = withContext(Dispatchers.IO) {
        val flightNum = entry.flightNumber?.replace(" ", "")?.trim()
        if (flightNum.isNullOrBlank()) {
            return@withContext TelemetryUpdateResult(entry, false, "No flight number assigned.")
        }

        val config = dao.getConfigOnce() ?: HouseholdConfigEntity()
        if (config.flightApiKey.isBlank()) {
            // Offline cache / fallback: keep cached Room entry intact
            return@withContext TelemetryUpdateResult(
                updatedEntry = entry,
                liveFetched = false,
                message = "Offline mode: configure AeroDataBox or AviationStack API key in FS CALENDAR Settings for live STD/STA & gate telemetry."
            )
        }

        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(config.baseTimeZone)
        }
        val dateStr = dateFmt.format(Date(entry.startMillis))

        return@withContext try {
            val enriched = when (config.flightApiProvider.uppercase(Locale.US)) {
                "AVIATIONSTACK" -> fetchAviationStack(entry, flightNum, config.flightApiKey)
                else -> fetchAeroDataBox(entry, flightNum, dateStr, config.flightApiKey)
            }
            if (enriched != null) {
                dao.upsertEntry(enriched)
                TelemetryUpdateResult(enriched, true, "Live telemetry synced for ${entry.flightNumber}.")
            } else {
                TelemetryUpdateResult(entry, false, "No live schedule returned; showing cached data.")
            }
        } catch (e: Exception) {
            TelemetryUpdateResult(entry, false, "Telemetry lookup failed (${e.message}); showing cached data.")
        }
    }

    private fun fetchAeroDataBox(
        entry: RosterEntryEntity,
        flightNum: String,
        dateStr: String,
        apiKey: String
    ): RosterEntryEntity? {
        val url = URL("https://aerodatabox.p.rapidapi.com/flights/number/${URLEncoder.encode(flightNum, "UTF-8")}/$dateStr")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("X-RapidAPI-Key", apiKey)
            setRequestProperty("X-RapidAPI-Host", "aerodatabox.p.rapidapi.com")
        }
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            return null
        }
        val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
        conn.disconnect()

        val arr = JSONArray(body)
        if (arr.length() == 0) return null
        val flight = arr.getJSONObject(0)

        val dep = flight.optJSONObject("departure")
        val arrObj = flight.optJSONObject("arrival")
        val aircraft = flight.optJSONObject("aircraft")

        val schedDepStr = dep?.optJSONObject("scheduledTime")?.optString("utc")
            ?: dep?.optJSONObject("scheduledTimeUtc")?.toString()
        val revDepStr = dep?.optJSONObject("revisedTime")?.optString("utc")
        val schedArrStr = arrObj?.optJSONObject("scheduledTime")?.optString("utc")
        val revArrStr = arrObj?.optJSONObject("revisedTime")?.optString("utc")

        val depMillis = parseIsoMillis(revDepStr) ?: parseIsoMillis(schedDepStr) ?: entry.startMillis
        val arrMillis = parseIsoMillis(revArrStr) ?: parseIsoMillis(schedArrStr) ?: entry.endMillis
        val schedArrMillis = parseIsoMillis(schedArrStr)
        val revArrMillis = parseIsoMillis(revArrStr)

        val delayMin = if (schedArrMillis != null && revArrMillis != null) {
            ((revArrMillis - schedArrMillis) / 60000L).toInt()
        } else 0

        val status = when {
            delayMin > 15 -> "DELAYED"
            delayMin < -15 -> "EARLY"
            else -> "ON_TIME"
        }

        val terminal = dep?.optString("terminal")?.takeIf { it.isNotBlank() && it != "null" }
            ?: arrObj?.optString("terminal")?.takeIf { it.isNotBlank() && it != "null" }
        val gate = dep?.optString("gate")?.takeIf { it.isNotBlank() && it != "null" }
            ?: arrObj?.optString("gate")?.takeIf { it.isNotBlank() && it != "null" }
        val aircraftModel = aircraft?.optString("model")?.takeIf { it.isNotBlank() && it != "null" }

        return entry.copy(
            startMillis = depMillis,
            endMillis = if (arrMillis > depMillis) arrMillis else entry.endMillis,
            isAllDay = false,
            terminal = terminal ?: entry.terminal,
            gate = gate ?: entry.gate,
            aircraftType = aircraftModel ?: entry.aircraftType,
            delayMinutes = delayMin,
            statusLabel = status,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun fetchAviationStack(
        entry: RosterEntryEntity,
        flightNum: String,
        apiKey: String
    ): RosterEntryEntity? {
        val url = URL(
            "https://api.aviationstack.com/v1/flights?access_key=${URLEncoder.encode(apiKey, "UTF-8")}&flight_iata=${URLEncoder.encode(flightNum, "UTF-8")}&limit=1"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
        }
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            return null
        }
        val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
        conn.disconnect()

        val data = JSONObject(body).optJSONArray("data") ?: return null
        if (data.length() == 0) return null
        val flight = data.getJSONObject(0)

        val dep = flight.optJSONObject("departure")
        val arrObj = flight.optJSONObject("arrival")
        val aircraft = flight.optJSONObject("aircraft")

        val depMillis = parseIsoMillis(dep?.optString("estimated"))
            ?: parseIsoMillis(dep?.optString("scheduled"))
            ?: entry.startMillis
        val arrMillis = parseIsoMillis(arrObj?.optString("estimated"))
            ?: parseIsoMillis(arrObj?.optString("scheduled"))
            ?: entry.endMillis

        val delayMin = arrObj?.optInt("delay", 0) ?: dep?.optInt("delay", 0) ?: 0
        val status = when {
            delayMin > 15 -> "DELAYED"
            delayMin < -15 -> "EARLY"
            else -> "ON_TIME"
        }

        val terminal = dep?.optString("terminal")?.takeIf { it.isNotBlank() && it != "null" }
            ?: arrObj?.optString("terminal")?.takeIf { it.isNotBlank() && it != "null" }
        val gate = dep?.optString("gate")?.takeIf { it.isNotBlank() && it != "null" }
            ?: arrObj?.optString("gate")?.takeIf { it.isNotBlank() && it != "null" }
        val aircraftModel = aircraft?.optString("iata")?.takeIf { it.isNotBlank() && it != "null" }

        return entry.copy(
            startMillis = depMillis,
            endMillis = if (arrMillis > depMillis) arrMillis else entry.endMillis,
            isAllDay = false,
            terminal = terminal ?: entry.terminal,
            gate = gate ?: entry.gate,
            aircraftType = aircraftModel ?: entry.aircraftType,
            delayMinutes = delayMin,
            statusLabel = status,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun parseIsoMillis(iso: String?): Long? {
        if (iso.isNullOrBlank() || iso == "null") return null
        return try {
            OffsetDateTime.parse(iso.replace(" ", "T")).toInstant().toEpochMilli()
        } catch (_: Exception) {
            try {
                Instant.parse(iso).toEpochMilli()
            } catch (_: Exception) {
                null
            }
        }
    }

    companion object {
        fun computeLayoverClocks(
            destIata: String,
            baseIata: String = "DOH",
            baseTimeZone: String = "Asia/Qatar"
        ): LayoverClockSnapshot {
            val now = Instant.now()
            val baseZone = runCatching { ZoneId.of(baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
            val airport = CalendarEmojiMapper.resolveAirport(destIata)
            val destZone = runCatching { ZoneId.of(airport?.timeZoneId ?: "UTC") }.getOrDefault(ZoneId.of("UTC"))

            val baseZdt = ZonedDateTime.ofInstant(now, baseZone)
            val destZdt = ZonedDateTime.ofInstant(now, destZone)

            val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
            val dateFmt = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US)

            val offsetDiffSeconds = destZdt.offset.totalSeconds - baseZdt.offset.totalSeconds
            val offsetDiffHours = offsetDiffSeconds / 3600.0
            val diffLabel = when {
                abs(offsetDiffHours) < 0.01 -> "Same time"
                offsetDiffHours > 0 -> "+${formatHours(offsetDiffHours)}h ahead"
                else -> "${formatHours(offsetDiffHours)}h behind"
            }

            // Compute overlapping waking hours (08:00–23:00 in both zones) expressed in base (Doha) time
            val overlappingBaseHours = mutableListOf<Int>()
            for (h in 0..23) {
                val sampleBase = baseZdt.withHour(h).withMinute(0)
                val sampleDest = sampleBase.withZoneSameInstant(destZone)
                if (h in 8..22 && sampleDest.hour in 8..22) {
                    overlappingBaseHours.add(h)
                }
            }

            val bestWindow = if (overlappingBaseHours.isEmpty()) {
                "Limited overlap"
            } else {
                val startH = overlappingBaseHours.first()
                val endH = (overlappingBaseHours.last() + 1) % 24
                String.format(Locale.US, "%02d:00–%02d:00 AST", startH, endH)
            }

            val isGoodNow = baseZdt.hour in 8..22 && destZdt.hour in 8..22

            return LayoverClockSnapshot(
                baseIata = baseIata,
                baseTimeFormatted = baseZdt.format(timeFmt),
                baseDateFormatted = baseZdt.format(dateFmt),
                destIata = airport?.iata ?: destIata.uppercase(Locale.US),
                destCity = airport?.city ?: destIata.uppercase(Locale.US),
                destFlag = airport?.flag ?: "🌍",
                destTimeFormatted = destZdt.format(timeFmt),
                destDateFormatted = destZdt.format(dateFmt),
                hourDiffLabel = diffLabel,
                bestCallWindowLabel = bestWindow,
                isGoodTimeToCallNow = isGoodNow
            )
        }

        private fun formatHours(h: Double): String {
            return if (h % 1.0 == 0.0) h.toInt().toString() else String.format(Locale.US, "%.1f", h)
        }
    }
}
