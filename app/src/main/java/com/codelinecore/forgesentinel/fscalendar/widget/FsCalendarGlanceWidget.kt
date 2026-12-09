package com.codelinecore.forgesentinel.fscalendar.widget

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
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.codelinecore.forgesentinel.WidgetAppearancePrefs
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarEventEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarEmojiMapper
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.FsCalendarActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal data class CalendarWidgetSnapshot(
    val monthTitle: String,
    val statusBadge: String,
    val todayDayOfMonth: Int,
    val cells: List<CalendarDayCell>,
    val nextEventLine: String,
    val countdown: String
)

internal data class CalendarDayCell(
    val day: Int,
    val inMonth: Boolean,
    val isToday: Boolean,
    val hasEvent: Boolean
)

internal suspend fun loadCalendarWidgetSnapshot(context: Context): CalendarWidgetSnapshot {
    val dao = FsCalendarDatabase.getInstance(context).dao()
    val events = runCatching { dao.getAllEventsOnce() }.getOrDefault(emptyList())
    val settings = runCatching { dao.getSettingsOnce() }.getOrNull() ?: CalendarSettingsEntity()

    val tz = TimeZone.getTimeZone(settings.baseTimeZone)
    val now = System.currentTimeMillis()
    val cal = Calendar.getInstance(tz).apply { timeInMillis = now }
    val currentYear = cal.get(Calendar.YEAR)
    val currentMonth = cal.get(Calendar.MONTH)
    val todayDay = cal.get(Calendar.DAY_OF_MONTH)

    val monthTitle = SimpleDateFormat("MMMM yyyy", Locale.US).apply { timeZone = tz }.format(Date(now))

    // Collect which day-of-month numbers in the current month have events
    val eventDays = HashSet<Int>()
    val evCal = Calendar.getInstance(tz)
    for (ev in events) {
        evCal.timeInMillis = ev.startMillis
        if (evCal.get(Calendar.YEAR) == currentYear && evCal.get(Calendar.MONTH) == currentMonth) {
            eventDays.add(evCal.get(Calendar.DAY_OF_MONTH))
        }
    }

    // Build 6x7 Google Calendar-style month grid starting on Sunday
    val firstOfMonth = Calendar.getInstance(tz).apply {
        set(Calendar.YEAR, currentYear)
        set(Calendar.MONTH, currentMonth)
        set(Calendar.DAY_OF_MONTH, 1)
    }
    val startOffset = firstOfMonth.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY // 0..6
    val gridCal = (firstOfMonth.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, -startOffset) }
    val cells = ArrayList<CalendarDayCell>(42)
    for (i in 0 until 42) {
        val inMonth = gridCal.get(Calendar.MONTH) == currentMonth
        val d = gridCal.get(Calendar.DAY_OF_MONTH)
        cells.add(
            CalendarDayCell(
                day = d,
                inMonth = inMonth,
                isToday = inMonth && d == todayDay,
                hasEvent = inMonth && eventDays.contains(d)
            )
        )
        gridCal.add(Calendar.DAY_OF_MONTH, 1)
    }

    val householdStatusEvent = events.firstOrNull {
        now in it.startMillis..it.endMillis &&
            (it.category == EventCategory.FLIGHT || it.category == EventCategory.STANDBY || it.category == EventCategory.LEAVE)
    }
    val (statusEmoji, statusLabel) = CalendarEmojiMapper.liveStatusBadge(householdStatusEvent)

    val nextEvent = events.filter { it.endMillis >= now }.minByOrNull { it.startMillis }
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

    val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }
    val nextEventLine = nextEvent?.let {
        val t = if (it.isAllDay) "ALL DAY" else timeFmt.format(Date(it.startMillis))
        "$t • ${it.emojiPrefix} ${it.title}"
    } ?: "No upcoming events • Tap to add"

    return CalendarWidgetSnapshot(
        monthTitle = monthTitle,
        statusBadge = "$statusEmoji $statusLabel",
        todayDayOfMonth = todayDay,
        cells = cells,
        nextEventLine = nextEventLine,
        countdown = countdown
    )
}

@Composable
internal fun GoogleStyleCalendarContent(
    snapshot: CalendarWidgetSnapshot,
    openIntent: Intent,
    showFooterEvent: Boolean = true
) {
    val weekHeaders = listOf("S", "M", "T", "W", "T", "F", "S")

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionStartActivity(openIntent))
    ) {
        // Month + Live Status Header (Google Calendar widget style)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = snapshot.monthTitle,
                style = TextStyle(
                    color = ColorProvider(Color(0xFFF8FAFC)),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight()
            )
            Text(
                text = snapshot.statusBadge,
                style = TextStyle(
                    color = ColorProvider(Color(0xFF06B6D4)),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
        }

        Spacer(modifier = GlanceModifier.height(4.dp))

        // Day-of-week header row
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            weekHeaders.forEach { d ->
                Box(
                    modifier = GlanceModifier.defaultWeight(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = d,
                        style = TextStyle(
                            color = ColorProvider(Color(0xFF94A3B8)),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        ),
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.height(2.dp))

        // 6-row Month Grid
        for (week in 0 until 6) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (col in 0 until 7) {
                    val cell = snapshot.cells[week * 7 + col]
                    val textColor = when {
                        cell.isToday -> Color(0xFF0B0D10)
                        cell.hasEvent -> Color(0xFF38BDF8)
                        cell.inMonth -> Color(0xFFF1F5F9)
                        else -> Color(0xFF475569)
                    }
                    Box(
                        modifier = GlanceModifier.defaultWeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        val cellLabel = if (cell.hasEvent && !cell.isToday) "${cell.day}•" else "${cell.day}"
                        Box(
                            modifier = if (cell.isToday) {
                                GlanceModifier
                                    .background(Color(0xFFFF6B00))
                                    .cornerRadius(9.dp)
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            } else {
                                GlanceModifier.padding(horizontal = 2.dp, vertical = 1.dp)
                            },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cellLabel,
                                style = TextStyle(
                                    color = ColorProvider(textColor),
                                    fontSize = 10.sp,
                                    fontWeight = if (cell.isToday || cell.hasEvent) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                ),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        if (showFooterEvent) {
            Spacer(modifier = GlanceModifier.height(4.dp))
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .background(Color(0xFF1E242E))
                    .cornerRadius(8.dp)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = snapshot.nextEventLine,
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFF8FAFC)),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                Text(
                    text = snapshot.countdown,
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFF59E0B)),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

class FsCalendarGlanceWidget : GlanceAppWidget() {

    companion object {
        private val COMPACT_2X2 = DpSize(140.dp, 120.dp)
        private val MONTH_4X3 = DpSize(250.dp, 180.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(COMPACT_2X2, MONTH_4X3))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = loadCalendarWidgetSnapshot(context)
        val openIntent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val calOpacity = WidgetAppearancePrefs.getCalendarOpacity(context)
        val borderColor = WidgetAppearancePrefs.withOpacity(Color(0xFF2A313D), calOpacity)
        val surfaceColor = WidgetAppearancePrefs.withOpacity(Color(0xFF14181F), calOpacity)

        provideContent {
            val size = LocalSize.current
            val showFooter = size.height >= 170.dp

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(borderColor))
                    .cornerRadius(18.dp)
                    .padding(1.dp)
            ) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(surfaceColor))
                        .cornerRadius(17.dp)
                        .padding(10.dp)
                ) {
                    GoogleStyleCalendarContent(
                        snapshot = snapshot,
                        openIntent = openIntent,
                        showFooterEvent = showFooter
                    )
                }
            }
        }
    }
}
