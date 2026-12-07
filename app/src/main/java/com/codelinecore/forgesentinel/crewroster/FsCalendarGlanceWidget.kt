package com.codelinecore.forgesentinel.crewroster

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

class FsCalendarGlanceWidget : GlanceAppWidget() {

    companion object {
        private val COMPACT_2X2 = DpSize(140.dp, 120.dp)
        private val WIDE_4X2 = DpSize(270.dp, 120.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(COMPACT_2X2, WIDE_4X2))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = CrewRosterDatabase.getInstance(context).crewRosterDao()
        val entries = runCatching { dao.getAllEntriesOnce() }.getOrDefault(emptyList())
        val config = runCatching { dao.getConfigOnce() }.getOrNull() ?: HouseholdConfigEntity()

        val now = System.currentTimeMillis()
        val activeEntry = entries.firstOrNull { now in it.startMillis..it.endMillis }
            ?: entries.firstOrNull { it.startMillis >= now }
        val nextFamilyOrLeave = entries.firstOrNull {
            (it.dutyType == DutyType.FAMILY || it.dutyType == DutyType.LEAVE) && it.endMillis >= now
        }

        val (statusBadge, _) = CalendarEmojiMapper.liveStatusBadge(activeEntry)
        val headerTitle = when {
            activeEntry == null -> "No Roster Loaded"
            activeEntry.dutyType == DutyType.FLIGHT ->
                "${activeEntry.flightNumber ?: "FLIGHT"} • ${activeEntry.destinationCity ?: activeEntry.destinationIata ?: "Away"}"
            activeEntry.dutyType == DutyType.STANDBY -> "${config.crewName} on Standby (PSBY)"
            activeEntry.dutyType == DutyType.LEAVE -> "${config.crewName} Annual Leave"
            activeEntry.dutyType == DutyType.OFF || activeEntry.dutyType == DutyType.REST -> "${config.crewName} Off in ${config.baseIata}"
            else -> activeEntry.title
        }

        val countdownLabel = if (activeEntry != null) {
            val targetMs = if (now in activeEntry.startMillis..activeEntry.endMillis) activeEntry.endMillis else activeEntry.startMillis
            val diffHrs = ((targetMs - now) / 3_600_000L).coerceAtLeast(0L)
            val days = diffHrs / 24
            val hrs = diffHrs % 24
            val verb = if (now in activeEntry.startMillis..activeEntry.endMillis) {
                if (activeEntry.dutyType == DutyType.FLIGHT) "DOH in" else "Ends in"
            } else {
                "Starts in"
            }
            if (days > 0) "$verb ${days}d ${hrs}h" else "$verb ${hrs}h"
        } else {
            "Tap to scan"
        }

        val layoverClock = if (activeEntry?.dutyType == DutyType.FLIGHT && !activeEntry.destinationIata.isNullOrBlank()) {
            FlightTelemetryRepository.computeLayoverClocks(
                destIata = activeEntry.destinationIata,
                baseIata = config.baseIata,
                baseTimeZone = config.baseTimeZone
            )
        } else {
            FlightTelemetryRepository.computeLayoverClocks(
                destIata = config.baseIata,
                baseIata = config.baseIata,
                baseTimeZone = config.baseTimeZone
            )
        }

        val dateFmt = SimpleDateFormat("dd MMM", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(config.baseTimeZone)
        }
        val nextFamilyLabel = nextFamilyOrLeave?.let {
            "${it.emojiPrefix} ${it.title} (${dateFmt.format(Date(it.startMillis))})"
        } ?: "No upcoming leave/family"

        val accentColor = when {
            activeEntry == null -> Color(0xFF94A3B8)
            abs(activeEntry.delayMinutes) > 15 -> Color(0xFFEF4444)
            activeEntry.dutyType == DutyType.FLIGHT -> Color(0xFF06B6D4)
            activeEntry.dutyType == DutyType.STANDBY -> Color(0xFFF59E0B)
            activeEntry.dutyType == DutyType.LEAVE -> Color(0xFF10B981)
            else -> Color(0xFF94A3B8)
        }

        val openIntent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        provideContent {
            val size = LocalSize.current
            val isWide = size.width >= 240.dp

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(Color(0xFF1E242E)))
                    .cornerRadius(18.dp)
                    .padding(1.dp)
                    .clickable(actionStartActivity(openIntent))
            ) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(Color(0xFF12161C)))
                        .cornerRadius(17.dp)
                        .padding(12.dp)
                ) {
                    // Top brand + live status header
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusBadge,
                            style = TextStyle(fontSize = 15.sp)
                        )
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        Text(
                            text = "FS CALENDAR",
                            style = TextStyle(
                                color = ColorProvider(Color(0xFF94A3B8)),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = GlanceModifier.height(6.dp))

                    Text(
                        text = headerTitle,
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFF8FAFC)),
                            fontSize = if (isWide) 15.sp else 13.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )

                    Spacer(modifier = GlanceModifier.height(4.dp))

                    if (!isWide) {
                        // Compact 2x2
                        Text(
                            text = countdownLabel,
                            style = TextStyle(
                                color = ColorProvider(accentColor),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.height(4.dp))
                        Text(
                            text = "${layoverClock.baseIata} ${layoverClock.baseTimeFormatted}",
                            style = TextStyle(
                                color = ColorProvider(Color(0xFF94A3B8)),
                                fontSize = 11.sp
                            ),
                            maxLines = 1
                        )
                    } else {
                        // Wide 4x2 sub-metrics row
                        Row(
                            modifier = GlanceModifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = GlanceModifier.defaultWeight()) {
                                Text(
                                    text = "COUNTDOWN",
                                    style = TextStyle(
                                        color = ColorProvider(Color(0xFF64748B)),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Text(
                                    text = countdownLabel,
                                    style = TextStyle(
                                        color = ColorProvider(accentColor),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                            }
                            Spacer(modifier = GlanceModifier.width(8.dp))
                            Column(modifier = GlanceModifier.defaultWeight()) {
                                Text(
                                    text = "DUAL CLOCK",
                                    style = TextStyle(
                                        color = ColorProvider(Color(0xFF64748B)),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                                Text(
                                    text = "${layoverClock.baseIata} ${layoverClock.baseTimeFormatted} • ${layoverClock.destIata} ${layoverClock.destTimeFormatted}",
                                    style = TextStyle(
                                        color = ColorProvider(Color(0xFFF8FAFC)),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    maxLines = 1
                                )
                            }
                        }

                        Spacer(modifier = GlanceModifier.height(6.dp))

                        Text(
                            text = nextFamilyLabel,
                            style = TextStyle(
                                color = ColorProvider(Color(0xFF94A3B8)),
                                fontSize = 11.sp
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
