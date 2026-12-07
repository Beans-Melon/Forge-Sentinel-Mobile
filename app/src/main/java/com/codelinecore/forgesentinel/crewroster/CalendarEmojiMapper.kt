package com.codelinecore.forgesentinel.crewroster

import java.util.Locale

data class AirportMeta(
    val iata: String,
    val city: String,
    val flag: String,
    val timeZoneId: String,
    val climate: String // TROPICAL, TEMPERATE, DESERT, COLD
)

/**
 * Module 2: Smart Emoji, IATA-to-Country Flag, Timezone & Visual Tagging Engine.
 */
object CalendarEmojiMapper {
    val AIRPORTS: Map<String, AirportMeta> = linkedMapOf(
        "DOH" to AirportMeta("DOH", "Doha", "🇶🇦", "Asia/Qatar", "DESERT"),
        "JED" to AirportMeta("JED", "Jeddah", "🇸🇦", "Asia/Riyadh", "DESERT"),
        "RUH" to AirportMeta("RUH", "Riyadh", "🇸🇦", "Asia/Riyadh", "DESERT"),
        "DXB" to AirportMeta("DXB", "Dubai", "🇦🇪", "Asia/Dubai", "DESERT"),
        "AUH" to AirportMeta("AUH", "Abu Dhabi", "🇦🇪", "Asia/Dubai", "DESERT"),
        "KUL" to AirportMeta("KUL", "Kuala Lumpur", "🇲🇾", "Asia/Kuala_Lumpur", "TROPICAL"),
        "IAD" to AirportMeta("IAD", "Washington", "🇺🇸", "America/New_York", "TEMPERATE"),
        "JFK" to AirportMeta("JFK", "New York", "🇺🇸", "America/New_York", "TEMPERATE"),
        "LAX" to AirportMeta("LAX", "Los Angeles", "🇺🇸", "America/Los_Angeles", "TEMPERATE"),
        "ORD" to AirportMeta("ORD", "Chicago", "🇺🇸", "America/Chicago", "COLD"),
        "DFW" to AirportMeta("DFW", "Dallas", "🇺🇸", "America/Chicago", "TEMPERATE"),
        "MIA" to AirportMeta("MIA", "Miami", "🇺🇸", "America/New_York", "TROPICAL"),
        "MAD" to AirportMeta("MAD", "Madrid", "🇪🇸", "Europe/Madrid", "TEMPERATE"),
        "BCN" to AirportMeta("BCN", "Barcelona", "🇪🇸", "Europe/Madrid", "TEMPERATE"),
        "BKK" to AirportMeta("BKK", "Bangkok", "🇹🇭", "Asia/Bangkok", "TROPICAL"),
        "HKT" to AirportMeta("HKT", "Phuket", "🇹🇭", "Asia/Bangkok", "TROPICAL"),
        "MNL" to AirportMeta("MNL", "Manila", "🇵🇭", "Asia/Manila", "TROPICAL"),
        "CEB" to AirportMeta("CEB", "Cebu", "🇵🇭", "Asia/Manila", "TROPICAL"),
        "HKG" to AirportMeta("HKG", "Hong Kong", "🇭🇰", "Asia/Hong_Kong", "TROPICAL"),
        "LHR" to AirportMeta("LHR", "London", "🇬🇧", "Europe/London", "COLD"),
        "MAN" to AirportMeta("MAN", "Manchester", "🇬🇧", "Europe/London", "COLD"),
        "CDG" to AirportMeta("CDG", "Paris", "🇫🇷", "Europe/Paris", "TEMPERATE"),
        "FRA" to AirportMeta("FRA", "Frankfurt", "🇩🇪", "Europe/Berlin", "COLD"),
        "MUC" to AirportMeta("MUC", "Munich", "🇩🇪", "Europe/Berlin", "COLD"),
        "AMS" to AirportMeta("AMS", "Amsterdam", "🇳🇱", "Europe/Amsterdam", "COLD"),
        "FCO" to AirportMeta("FCO", "Rome", "🇮🇹", "Europe/Rome", "TEMPERATE"),
        "MXP" to AirportMeta("MXP", "Milan", "🇮🇹", "Europe/Rome", "TEMPERATE"),
        "ZRH" to AirportMeta("ZRH", "Zurich", "🇨🇭", "Europe/Zurich", "COLD"),
        "IST" to AirportMeta("IST", "Istanbul", "🇹🇷", "Europe/Istanbul", "TEMPERATE"),
        "SIN" to AirportMeta("SIN", "Singapore", "🇸🇬", "Asia/Singapore", "TROPICAL"),
        "NRT" to AirportMeta("NRT", "Tokyo", "🇯🇵", "Asia/Tokyo", "TEMPERATE"),
        "HND" to AirportMeta("HND", "Tokyo", "🇯🇵", "Asia/Tokyo", "TEMPERATE"),
        "ICN" to AirportMeta("ICN", "Seoul", "🇰🇷", "Asia/Seoul", "COLD"),
        "SYD" to AirportMeta("SYD", "Sydney", "🇦🇺", "Australia/Sydney", "TEMPERATE"),
        "MEL" to AirportMeta("MEL", "Melbourne", "🇦🇺", "Australia/Melbourne", "TEMPERATE"),
        "CAI" to AirportMeta("CAI", "Cairo", "🇪🇬", "Africa/Cairo", "DESERT"),
        "BOM" to AirportMeta("BOM", "Mumbai", "🇮🇳", "Asia/Kolkata", "TROPICAL"),
        "DEL" to AirportMeta("DEL", "Delhi", "🇮🇳", "Asia/Kolkata", "TEMPERATE"),
        "CGK" to AirportMeta("CGK", "Jakarta", "🇮🇩", "Asia/Jakarta", "TROPICAL"),
        "DPS" to AirportMeta("DPS", "Bali", "🇮🇩", "Asia/Makassar", "TROPICAL"),
        "MLE" to AirportMeta("MLE", "Malé", "🇲🇻", "Indian/Maldives", "TROPICAL"),
        "CMB" to AirportMeta("CMB", "Colombo", "🇱🇰", "Asia/Colombo", "TROPICAL"),
        "SGN" to AirportMeta("SGN", "Ho Chi Minh", "🇻🇳", "Asia/Ho_Chi_Minh", "TROPICAL"),
        "HAN" to AirportMeta("HAN", "Hanoi", "🇻🇳", "Asia/Ho_Chi_Minh", "TROPICAL")
    )

    private val CITY_ALIASES: Map<String, String> = mapOf(
        "WASHINGTON" to "IAD",
        "MADRID" to "MAD",
        "BANGKOK" to "BKK",
        "JEDDAH" to "JED",
        "RIYADH" to "RUH",
        "KUALA LUMPUR" to "KUL",
        "MANILA" to "MNL",
        "LONDON" to "LHR",
        "PARIS" to "CDG",
        "NEW YORK" to "JFK",
        "LOS ANGELES" to "LAX",
        "CHICAGO" to "ORD",
        "DALLAS" to "DFW",
        "MIAMI" to "MIA",
        "SINGAPORE" to "SIN",
        "TOKYO" to "NRT",
        "SEOUL" to "ICN",
        "SYDNEY" to "SYD",
        "MELBOURNE" to "MEL",
        "DUBAI" to "DXB",
        "FRANKFURT" to "FRA",
        "AMSTERDAM" to "AMS",
        "ROME" to "FCO",
        "MILAN" to "MXP",
        "ISTANBUL" to "IST",
        "HONG KONG" to "HKG",
        "DOHA" to "DOH",
        "BARCELONA" to "BCN",
        "ZURICH" to "ZRH",
        "CAIRO" to "CAI",
        "BALI" to "DPS",
        "MALDIVES" to "MLE"
    )

    val PICKER_TABS: LinkedHashMap<String, List<String>> = linkedMapOf(
        "Flags" to listOf("🇶🇦", "🇸🇦", "🇲🇾", "🇺🇸", "🇪🇸", "🇹🇭", "🇵🇭", "🇭🇰", "🇬🇧", "🇫🇷", "🇦🇪", "🇯🇵", "🇸🇬", "🇦🇺", "🇮🇹", "🇩🇪"),
        "Vehicles" to listOf("✈️", "🛫", "🛬", "🚗", "🚕", "🚆", "🛳️", "🚁", "🚌", "🚐"),
        "Faces" to listOf("😎", "👨‍👧", "👨‍👩‍👧", "😴", "😊", "🥳", "🤗", "💼", "🧳"),
        "Shapes & Status" to listOf("🔵", "🟡", "🟢", "🔴", "🟣", "⚪", "⏳", "🛡️", "⚡", "🔔"),
        "Icons & Travel" to listOf("🌴", "🏠", "🎢", "🏖️", "🏨", "🎫", "🛂", "🍽️", "📅", "📍")
    )

    fun resolveAirport(token: String?): AirportMeta? {
        if (token.isNullOrBlank()) return null
        val up = token.trim().uppercase(Locale.US)
        AIRPORTS[up]?.let { return it }
        CITY_ALIASES[up]?.let { return AIRPORTS[it] }
        for ((city, iata) in CITY_ALIASES) {
            if (up.contains(city)) return AIRPORTS[iata]
        }
        return null
    }

    fun flagForIata(iata: String?): String = resolveAirport(iata)?.flag ?: "🌐"

    fun prefixForDuty(dutyType: String, destinationIata: String? = null): String = when (dutyType) {
        DutyType.FLIGHT -> "✈️${flagForIata(destinationIata)}"
        DutyType.STANDBY -> "⏳🇶🇦"
        DutyType.LEAVE -> "🌴"
        DutyType.OFF, DutyType.REST -> "🏠"
        DutyType.FAMILY -> "👨‍👩‍👧"
        else -> "📅"
    }

    fun formatCalendarSummary(entry: RosterEntryEntity, includeEmojis: Boolean): String {
        val core = when (entry.dutyType) {
            DutyType.FLIGHT -> {
                val city = entry.destinationCity ?: resolveAirport(entry.destinationIata)?.city ?: entry.destinationIata ?: entry.title
                val iataPart = entry.destinationIata?.let { " ($it)" } ?: ""
                val fltPart = entry.flightNumber?.let { " - $it" } ?: ""
                "${entry.crewLabel} Flight: $city$iataPart$fltPart"
            }
            DutyType.STANDBY -> "${entry.crewLabel} Standby (PSBY)"
            DutyType.LEAVE -> "${entry.crewLabel} Annual Leave (LVE)"
            DutyType.OFF -> "${entry.crewLabel} OFF"
            DutyType.REST -> "${entry.crewLabel} REST"
            else -> entry.title
        }
        if (!includeEmojis) return core
        val prefix = entry.emojiPrefix.ifBlank { prefixForDuty(entry.dutyType, entry.destinationIata) }
        return "$prefix $core"
    }

    fun liveStatusBadge(entry: RosterEntryEntity?): Pair<String, String> {
        if (entry == null) return "🟢🏠" to "OFF / IN DOHA"
        if (entry.delayMinutes > 15 || entry.statusLabel == "DELAYED") {
            val flt = entry.flightNumber ?: entry.destinationIata ?: "FLIGHT"
            return "🔴🛫" to "DELAYED (+${entry.delayMinutes}m): $flt"
        }
        return when (entry.dutyType) {
            DutyType.FLIGHT -> {
                val flag = flagForIata(entry.destinationIata)
                val dest = entry.destinationIata ?: entry.destinationCity ?: "AWAY"
                val flt = entry.flightNumber?.let { " ($it)" } ?: ""
                "🔵✈️$flag" to "IN FLIGHT / LAYOVER: $dest$flt"
            }
            DutyType.STANDBY -> "🟡⏳🇶🇦" to "STANDBY (PSBY)"
            DutyType.LEAVE -> "🟢🌴" to "ANNUAL LEAVE IN DOHA"
            DutyType.OFF, DutyType.REST -> "🟢🏠" to "OFF / REST IN DOHA"
            else -> "🟢😎" to entry.title.uppercase(Locale.US)
        }
    }
}
