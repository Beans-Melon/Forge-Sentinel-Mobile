package com.codelinecore.forgesentinel.fscalendar.domain.parser

import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import java.util.Locale

data class AirportMeta(
    val iata: String,
    val city: String,
    val country: String,
    val flag: String,
    val timeZoneId: String,
    val climate: String // TROPICAL, COLD, DESERT, TEMPERATE
)

object CalendarEmojiMapper {

    val AIRPORTS: Map<String, AirportMeta> = mapOf(
        "DOH" to AirportMeta("DOH", "Doha", "Qatar", "🇶🇦", "Asia/Qatar", "DESERT"),
        "JED" to AirportMeta("JED", "Jeddah", "Saudi Arabia", "🇸🇦", "Asia/Riyadh", "DESERT"),
        "RUH" to AirportMeta("RUH", "Riyadh", "Saudi Arabia", "🇸🇦", "Asia/Riyadh", "DESERT"),
        "DXB" to AirportMeta("DXB", "Dubai", "UAE", "🇦🇪", "Asia/Dubai", "DESERT"),
        "AUH" to AirportMeta("AUH", "Abu Dhabi", "UAE", "🇦🇪", "Asia/Dubai", "DESERT"),
        "KUL" to AirportMeta("KUL", "Kuala Lumpur", "Malaysia", "🇲🇾", "Asia/Kuala_Lumpur", "TROPICAL"),
        "IAD" to AirportMeta("IAD", "Washington", "United States", "🇺🇸", "America/New_York", "COLD"),
        "JFK" to AirportMeta("JFK", "New York", "United States", "🇺🇸", "America/New_York", "COLD"),
        "LAX" to AirportMeta("LAX", "Los Angeles", "United States", "🇺🇸", "America/Los_Angeles", "TEMPERATE"),
        "ORD" to AirportMeta("ORD", "Chicago", "United States", "🇺🇸", "America/Chicago", "COLD"),
        "DFW" to AirportMeta("DFW", "Dallas", "United States", "🇺🇸", "America/Chicago", "TEMPERATE"),
        "MAD" to AirportMeta("MAD", "Madrid", "Spain", "🇪🇸", "Europe/Madrid", "TEMPERATE"),
        "BCN" to AirportMeta("BCN", "Barcelona", "Spain", "🇪🇸", "Europe/Madrid", "TEMPERATE"),
        "BKK" to AirportMeta("BKK", "Bangkok", "Thailand", "🇹🇭", "Asia/Bangkok", "TROPICAL"),
        "HKT" to AirportMeta("HKT", "Phuket", "Thailand", "🇹🇭", "Asia/Bangkok", "TROPICAL"),
        "MNL" to AirportMeta("MNL", "Manila", "Philippines", "🇵🇭", "Asia/Manila", "TROPICAL"),
        "CEB" to AirportMeta("CEB", "Cebu", "Philippines", "🇵🇭", "Asia/Manila", "TROPICAL"),
        "HKG" to AirportMeta("HKG", "Hong Kong", "Hong Kong", "🇭🇰", "Asia/Hong_Kong", "TROPICAL"),
        "LHR" to AirportMeta("LHR", "London", "United Kingdom", "🇬🇧", "Europe/London", "COLD"),
        "MAN" to AirportMeta("MAN", "Manchester", "United Kingdom", "🇬🇧", "Europe/London", "COLD"),
        "CDG" to AirportMeta("CDG", "Paris", "France", "🇫🇷", "Europe/Paris", "TEMPERATE"),
        "FRA" to AirportMeta("FRA", "Frankfurt", "Germany", "🇩🇪", "Europe/Berlin", "COLD"),
        "MUC" to AirportMeta("MUC", "Munich", "Germany", "🇩🇪", "Europe/Berlin", "COLD"),
        "FCO" to AirportMeta("FCO", "Rome", "Italy", "🇮🇹", "Europe/Rome", "TEMPERATE"),
        "MXP" to AirportMeta("MXP", "Milan", "Italy", "🇮🇹", "Europe/Rome", "TEMPERATE"),
        "AMS" to AirportMeta("AMS", "Amsterdam", "Netherlands", "🇳🇱", "Europe/Amsterdam", "COLD"),
        "ZRH" to AirportMeta("ZRH", "Zurich", "Switzerland", "🇨🇭", "Europe/Zurich", "COLD"),
        "IST" to AirportMeta("IST", "Istanbul", "Turkey", "🇹🇷", "Europe/Istanbul", "TEMPERATE"),
        "SIN" to AirportMeta("SIN", "Singapore", "Singapore", "🇸🇬", "Asia/Singapore", "TROPICAL"),
        "NRT" to AirportMeta("NRT", "Tokyo", "Japan", "🇯🇵", "Asia/Tokyo", "TEMPERATE"),
        "HND" to AirportMeta("HND", "Tokyo", "Japan", "🇯🇵", "Asia/Tokyo", "TEMPERATE"),
        "ICN" to AirportMeta("ICN", "Seoul", "South Korea", "🇰🇷", "Asia/Seoul", "COLD"),
        "SYD" to AirportMeta("SYD", "Sydney", "Australia", "🇦🇺", "Australia/Sydney", "TEMPERATE"),
        "MEL" to AirportMeta("MEL", "Melbourne", "Australia", "🇦🇺", "Australia/Melbourne", "TEMPERATE"),
        "DPS" to AirportMeta("DPS", "Bali", "Indonesia", "🇮🇩", "Asia/Makassar", "TROPICAL"),
        "MLE" to AirportMeta("MLE", "Maldives", "Maldives", "🇲🇻", "Indian/Maldives", "TROPICAL"),
        "CAI" to AirportMeta("CAI", "Cairo", "Egypt", "🇪🇬", "Africa/Cairo", "DESERT"),
        "JNB" to AirportMeta("JNB", "Johannesburg", "South Africa", "🇿🇦", "Africa/Johannesburg", "TEMPERATE")
    )

    val CITY_ALIASES: Map<String, String> = mapOf(
        "DOHA" to "DOH", "JEDDAH" to "JED", "RIYADH" to "RUH", "DUBAI" to "DXB",
        "KUALA LUMPUR" to "KUL", "WASHINGTON" to "IAD", "NEW YORK" to "JFK",
        "LOS ANGELES" to "LAX", "CHICAGO" to "ORD", "DALLAS" to "DFW",
        "MADRID" to "MAD", "BARCELONA" to "BCN", "BANGKOK" to "BKK", "PHUKET" to "HKT",
        "MANILA" to "MNL", "CEBU" to "CEB", "HONG KONG" to "HKG", "LONDON" to "LHR",
        "PARIS" to "CDG", "FRANKFURT" to "FRA", "MUNICH" to "MUC", "ROME" to "FCO",
        "MILAN" to "MXP", "AMSTERDAM" to "AMS", "ZURICH" to "ZRH", "ISTANBUL" to "IST",
        "SINGAPORE" to "SIN", "TOKYO" to "NRT", "SEOUL" to "ICN", "SYDNEY" to "SYD",
        "MELBOURNE" to "MEL", "BALI" to "DPS", "MALDIVES" to "MLE", "CAIRO" to "CAI"
    )

    val PICKER_TABS: LinkedHashMap<String, List<String>> = linkedMapOf(
        "Flags" to listOf("🇶🇦", "🇸🇦", "🇲🇾", "🇺🇸", "🇪🇸", "🇹🇭", "🇵🇭", "🇭🇰", "🇬🇧", "🇫🇷", "🇦🇪", "🇯🇵", "🇸🇬", "🇦🇺", "🇮🇹", "🇩🇪"),
        "Vehicles" to listOf("✈️", "🛫", "🛬", "🚗", "🚕", "🚆", "🛳️", "🚁", "🚌", "🚐"),
        "Faces" to listOf("😎", "👨‍👧", "👨‍👩‍👧", "😴", "😊", "🥳", "🤗", "💼", "🧳"),
        "Shapes & Status" to listOf("🔵", "🟡", "🟢", "🔴", "🟣", "⚪", "⏳", "🛡️", "⚡", "🔔"),
        "Icons" to listOf("🏗️", "🏓", "🎂", "🌴", "🏠", "🎢", "🏖️", "🏨", "🎫", "📅")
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

    fun defaultEmojiForCategory(category: String, destIata: String? = null): String = when (category) {
        EventCategory.FLIGHT -> "✈️${flagForIata(destIata)}"
        EventCategory.STANDBY -> "⏳🇶🇦"
        EventCategory.LEAVE -> "🌴"
        EventCategory.OFF_REST -> "🏠"
        EventCategory.WORK_BIM -> "🏗️"
        EventCategory.FAMILY -> "👨‍👩‍👧"
        EventCategory.BIRTHDAY -> "🎂"
        EventCategory.URGENT -> "🔴"
        else -> "📅"
    }

    fun inferEmojiAndCategory(text: String): Pair<String, String> {
        val low = text.lowercase(Locale.US)
        return when {
            low.contains("pickleball") -> "🏓" to EventCategory.PERSONAL
            low.contains("bim") || low.contains("revit") || low.contains("architect") ||
                low.contains("site visit") || low.contains("cad") || low.contains("client") ||
                low.contains("meeting") || low.contains("deadline") -> "🏗️" to EventCategory.WORK_BIM
            low.contains("birthday") || low.contains("anniversary") -> "🎂" to EventCategory.BIRTHDAY
            low.contains("disneyland") || low.contains("theme park") -> "🎢" to EventCategory.FAMILY
            low.contains("family") || low.contains("dinner") || low.contains("school") -> "👨‍👩‍👧" to EventCategory.FAMILY
            low.contains("airport") || low.contains("pickup") || low.contains("commute") -> "🚗" to EventCategory.PERSONAL
            low.contains("standby") || low.contains("psby") -> "⏳🇶🇦" to EventCategory.STANDBY
            low.contains("leave") || low.contains("vacation") || low.contains("lve") -> "🌴" to EventCategory.LEAVE
            low.contains("urgent") || low.contains("critical") -> "🔴" to EventCategory.URGENT
            low.contains("flight") || low.contains("boarding") -> "✈️" to EventCategory.FLIGHT
            else -> "📅" to EventCategory.PERSONAL
        }
    }

    fun formatCalendarTitle(event: FsEventEntity, includeEmojis: Boolean): String {
        if (!includeEmojis) return event.title
        val prefix = event.emojiPrefix.ifBlank { defaultEmojiForCategory(event.category, event.destinationIata) }
        return if (event.title.startsWith(prefix)) event.title else "$prefix ${event.title}"
    }

    fun liveStatusBadge(event: FsEventEntity?): Pair<String, String> {
        if (event == null) return "🟢🌴" to "FREE IN DOHA"
        if (event.delayMinutes > 15 || event.statusLabel == "DELAYED" || event.category == EventCategory.URGENT) {
            return "🔴⚡" to "ALERT: ${event.flightNumber ?: event.title}"
        }
        return when (event.category) {
            EventCategory.FLIGHT -> {
                val flag = flagForIata(event.destinationIata)
                val dest = event.destinationIata ?: event.destinationCity ?: "FLIGHT"
                "🔵✈️$flag" to "IN FLIGHT / LAYOVER: $dest"
            }
            EventCategory.STANDBY -> "🟡⏳🇶🇦" to "STANDBY (PSBY)"
            EventCategory.LEAVE -> "🟢🌴" to "ANNUAL LEAVE (LVE)"
            EventCategory.OFF_REST -> "🟢🏠" to "OFF / FREE IN DOHA"
            EventCategory.WORK_BIM -> "🟡🏗️" to event.title
            EventCategory.FAMILY -> "🟢👨‍👩‍👧" to event.title
            EventCategory.BIRTHDAY -> "🟣🎂" to event.title
            else -> "🔵📅" to event.title
        }
    }
}
