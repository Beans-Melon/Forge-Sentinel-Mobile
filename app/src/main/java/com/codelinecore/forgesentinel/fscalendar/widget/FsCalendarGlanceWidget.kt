package com.codelinecore.forgesentinel.fscalendar.widget

import android.content.Context
import android.content.Intent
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
import com.codelinecore.forgesentinel.WidgetAppearancePrefs
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarEmojiMapper
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.FsCalendarActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class FsCalendarGlanceWidget : GlanceAppWidget() {

    companion object {
        private val COMPACT_2X2 = DpSize(140.dp, 120.dp)
        private val WIDE_4X2 = DpSize(270.dp, 120.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(COMPACT_2X2, WIDE_4X2))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = FsCalendarDatabase.getInstance(context).dao()
        val events = runCatching { dao.getAllEventsOnce() }.getOrDefault(emptyList())
        val settings = runCatching { dao.getSettingsOnce() }.getOrNull() ?: CalendarSettingsEntity()

        val now = System.currentTimeMillis()
        val todayEnd = now + 86_400_000L

        val householdStatusEvent = events.firstOrNull {
            now in it.startMillis..it.endMillis &&
                (it.category == EventCategory.FLIGHT || it.category == EventCategory.STANDBY || it.category == EventCategory.LEAVE)
        }
        val (statusEmoji, statusLabel) = CalendarEmojiMapper.liveStatusBadge(householdStatusEvent)

        val upcomingEvents = events.filter { it.endMillis >= now }.sortedBy { it.startMillis }
        val nextEvent = upcomingEvents.firstOrNull()
        val todayTimeline = upcomingEvents.filter { it.startMillis < todayEnd }.take(2)

        val countdown = if (nextEvent != null) {
            val target = if (now in nextEvent.startMillis..nextEvent.endMillis) nextEvent.endMillis else nextEvent.startMillis
            val mins = ((target - now) / 60_000L).coerceAtLeast(0L)
            val hrs = mins / 60
            val days = hrs / 24
            when {
                days > 0 -> "in ${days}d ${hrs % 24}h"
                hrs > 0 -> "in ${hrs}h ${mins % 60}m"
                else -> "in ${mins}m"
            }
        } else "All clear"

        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(settings.baseTimeZone)
        }

        val openIntent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val calOpacity = WidgetAppearancePrefs.getCalendarOpacity(context)
        val borderColor = WidgetAppearancePrefs.withOpacity(Color(0xFF2A313D), calOpacity)
        val surfaceColor = WidgetAppearancePrefs.withOpacity(Color(0xFF14181F), calOpacity)

        provideContent {
            val size = LocalSize.current
            val isWide = size.width >= 240.dp

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(borderColor))
                    .cornerRadius(18.dp)
                    .padding(1.dp)
                    .clickable(actionStartActivity(openIntent))
            ) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(surfaceColor))
                        .cornerRadius(17.dp)
                        .padding(12.dp)
                ) {
                    // Header: FS CALENDAR + Live Household/Flight Status Pill
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "FS CALENDAR",
                            style = TextStyle(
                                color = ColorProvider(Color(0xFF94A3B8)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                        Spacer(modifier = GlanceModifier.width(6.dp))
                        Text(
                            text = "$statusEmoji $statusLabel",
                            style = TextStyle(
                                color = ColorProvider(Color(0xFF06B6D4)),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    }

                    Spacer(modifier = GlanceModifier.height(6.dp))

                    if (!isWide) {
                        // Compact 2x2: Next event + countdown
                        Text(
                            text = nextEvent?.let { "${it.emojiPrefix} ${it.title}" } ?: "No upcoming events",
                            style = TextStyle(
                                color = ColorProvider(Color(0xFFF8FAFC)),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 2
                        )
                        Spacer(modifier = GlanceModifier.height(4.dp))
                        Text(
                            text = countdown,
                            style = TextStyle(
                                color = ColorProvider(Color(0xFFF59E0B)),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1
                        )
                    } else {
                        // Wide 4x2: Today's timeline + next countdown
                        if (todayTimeline.isEmpty()) {
                            Text(
                                text = nextEvent?.let { "Next: ${it.emojiPrefix} ${it.title} ($countdown)" }
                                    ?: "No events today • Tap to add",
                                style = TextStyle(
                                    color = ColorProvider(Color(0xFFF8FAFC)),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 2
                            )
                        } else {
                            todayTimeline.forEach { ev ->
                                val t = if (ev.isAllDay) "ALL DAY" else timeFmt.format(Date(ev.startMillis))
                                Row(
                                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = t,
                                        style = TextStyle(
                                            color = ColorProvider(Color(0xFF06B6D4)),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Spacer(modifier = GlanceModifier.width(8.dp))
                                    Text(
                                        text = "${ev.emojiPrefix} ${ev.title}",
                                        style = TextStyle(
                                            color = ColorProvider(Color(0xFFF8FAFC)),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }
                            Spacer(modifier = GlanceModifier.height(4.dp))
                            Text(
                                text = "Next $countdown",
                                style = TextStyle(
                                    color = ColorProvider(Color(0xFFF59E0B)),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
