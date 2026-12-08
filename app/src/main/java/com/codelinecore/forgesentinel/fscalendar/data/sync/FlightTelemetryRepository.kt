package com.codelinecore.forgesentinel.fscalendar.data.sync

import android.content.Context
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarEmojiMapper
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

data class TelemetryResult(
    val event: FsEventEntity,
    val liveFetched: Boolean,
    val message: String
)

class FlightTelemetryRepository(context: Context) {

    private val dao = FsCalendarDatabase.getInstance(context).dao()

    suspend fun enrichFlight(event: FsEventEntity): TelemetryResult = withContext(Dispatchers.IO) {
        val flt = event.flightNumber?.replace(" ", "")?.trim()
        if (flt.isNullOrBlank()) return@withContext TelemetryResult(event, false, "No flight number assigned.")

        val settings = dao.getSettingsOnce() ?: CalendarSettingsEntity()
        if (settings.flightApiKey.isBlank()) {
            return@withContext TelemetryResult(
                event,
                false,
                "Offline cache mode: add AeroDataBox or AviationStack API key in Settings for live STD/STA & gate."
            )
        }

        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(settings.baseTimeZone)
        }
        val dateStr = dateFmt.format(Date(event.startMillis))

        return@withContext try {
            val updated = when (settings.flightApiProvider.uppercase(Locale.US)) {
                "AVIATIONSTACK" -> fetchAviationStack(event, flt, settings.flightApiKey)
                else -> fetchAeroDataBox(event, flt, dateStr, settings.flightApiKey)
            }
            if (updated != null) {
                dao.upsertEvent(updated)
                TelemetryResult(updated, true, "Live telemetry synced for ${event.flightNumber}.")
            } else {
                TelemetryResult(event, false, "No live schedule returned; using cached data.")
            }
        } catch (e: Exception) {
            TelemetryResult(event, false, "Telemetry failed (${e.message}); using cached data.")
        }
    }

    private fun fetchAeroDataBox(event: FsEventEntity, flightNum: String, dateStr: String, apiKey: String): FsEventEntity? {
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

        val depMs = parseIso(dep?.optJSONObject("revisedTime")?.optString("utc"))
            ?: parseIso(dep?.optJSONObject("scheduledTime")?.optString("utc"))
            ?: event.startMillis
        val schedArr = parseIso(arrObj?.optJSONObject("scheduledTime")?.optString("utc"))
        val revArr = parseIso(arrObj?.optJSONObject("revisedTime")?.optString("utc"))
        val arrMs = revArr ?: schedArr ?: event.endMillis
        val delay = if (schedArr != null && revArr != null) ((revArr - schedArr) / 60_000L).toInt() else 0

        return event.copy(
            startMillis = depMs,
            endMillis = if (arrMs > depMs) arrMs else event.endMillis,
            isAllDay = false,
            terminal = dep?.optString("terminal")?.takeIf { it.isNotBlank() && it != "null" } ?: event.terminal,
            gate = dep?.optString("gate")?.takeIf { it.isNotBlank() && it != "null" } ?: event.gate,
            aircraftType = aircraft?.optString("model")?.takeIf { it.isNotBlank() && it != "null" } ?: event.aircraftType,
            delayMinutes = delay,
            statusLabel = when {
                delay > 15 -> "DELAYED"
                delay < -15 -> "EARLY"
                else -> "ON_TIME"
            },
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun fetchAviationStack(event: FsEventEntity, flightNum: String, apiKey: String): FsEventEntity? {
        val url = URL("https://api.aviationstack.com/v1/flights?access_key=${URLEncoder.encode(apiKey, "UTF-8")}&flight_iata=${URLEncoder.encode(flightNum, "UTF-8")}&limit=1")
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
        val depMs = parseIso(dep?.optString("estimated")) ?: parseIso(dep?.optString("scheduled")) ?: event.startMillis
        val arrMs = parseIso(arrObj?.optString("estimated")) ?: parseIso(arrObj?.optString("scheduled")) ?: event.endMillis
        val delay = arrObj?.optInt("delay", 0) ?: dep?.optInt("delay", 0) ?: 0

        return event.copy(
            startMillis = depMs,
            endMillis = if (arrMs > depMs) arrMs else event.endMillis,
            isAllDay = false,
            terminal = dep?.optString("terminal")?.takeIf { it.isNotBlank() && it != "null" } ?: event.terminal,
            gate = dep?.optString("gate")?.takeIf { it.isNotBlank() && it != "null" } ?: event.gate,
            delayMinutes = delay,
            statusLabel = when {
                delay > 15 -> "DELAYED"
                delay < -15 -> "EARLY"
                else -> "ON_TIME"
            },
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun parseIso(iso: String?): Long? {
        if (iso.isNullOrBlank() || iso == "null") return null
        return runCatching { OffsetDateTime.parse(iso.replace(" ", "T")).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(iso).toEpochMilli() }
            .getOrNull()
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
            val tFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
            val dFmt = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US)

            val diffHours = (destZdt.offset.totalSeconds - baseZdt.offset.totalSeconds) / 3600.0
            val diffLabel = when {
                abs(diffHours) < 0.01 -> "Same time"
                diffHours > 0 -> "+${fmtHours(diffHours)}h ahead"
                else -> "${fmtHours(diffHours)}h behind"
            }

            val overlap = (0..23).filter { h ->
                val sampleBase = baseZdt.withHour(h).withMinute(0)
                val sampleDest = sampleBase.withZoneSameInstant(destZone)
                h in 8..22 && sampleDest.hour in 8..22
            }
            val bestWindow = if (overlap.isEmpty()) "Limited overlap" else {
                String.format(Locale.US, "%02d:00–%02d:00 AST", overlap.first(), (overlap.last() + 1) % 24)
            }

            return LayoverClockSnapshot(
                baseIata = baseIata,
                baseTimeFormatted = baseZdt.format(tFmt),
                baseDateFormatted = baseZdt.format(dFmt),
                destIata = airport?.iata ?: destIata.uppercase(Locale.US),
                destCity = airport?.city ?: destIata.uppercase(Locale.US),
                destFlag = airport?.flag ?: "🌍",
                destTimeFormatted = destZdt.format(tFmt),
                destDateFormatted = destZdt.format(dFmt),
                hourDiffLabel = diffLabel,
                bestCallWindowLabel = bestWindow,
                isGoodTimeToCallNow = baseZdt.hour in 8..22 && destZdt.hour in 8..22
            )
        }

        private fun fmtHours(h: Double): String =
            if (h % 1.0 == 0.0) h.toInt().toString() else String.format(Locale.US, "%.1f", h)
    }
}
