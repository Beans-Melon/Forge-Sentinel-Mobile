package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WeekTimelineView(
    selectedDate: LocalDate,
    events: List<FsEventEntity>,
    zone: ZoneId,
    onSelectDate: (LocalDate) -> Unit,
    onEventClick: (FsEventEntity) -> Unit,
    onQuickCreateAtSlot: (LocalDate, Int) -> Unit
) {
    var spanDays by remember { mutableIntStateOf(7) } // 3, 5, or 7
    val today = remember { LocalDate.now(zone) }
    val nowTime = LocalTime.now(zone)
    val startOfSpan = remember(selectedDate, spanDays) {
        if (spanDays == 7) selectedDate.minusDays((selectedDate.dayOfWeek.value % 7).toLong())
        else selectedDate
    }
    val days = remember(startOfSpan, spanDays) { (0 until spanDays).map { startOfSpan.plusDays(it.toLong()) } }
    val dowFmt = remember { DateTimeFormatter.ofPattern("EEE", Locale.US) }
    val hourHeight = 56.dp

    Column(modifier = Modifier.fillMaxSize()) {
        // Span switcher (3D / 5D / 7D)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "LONG-PRESS SLOT TO QUICK-ADD",
                style = FsCalendarTheme.MonoTime,
                color = FsCalendarTheme.TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(3, 5, 7).forEach { count ->
                    val active = spanDays == count
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (active) FsCalendarTheme.SentinelCyan.copy(alpha = 0.2f) else FsCalendarTheme.CardSurface,
                        border = BorderStroke(1.dp, if (active) FsCalendarTheme.SentinelCyan else FsCalendarTheme.GridBorder),
                        modifier = Modifier.clickable { spanDays = count }
                    ) {
                        Text(
                            text = "${count}D",
                            style = FsCalendarTheme.MonoBadge,
                            color = if (active) FsCalendarTheme.SentinelCyan else FsCalendarTheme.TextSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // Synchronized Day Header Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FsCalendarTheme.CardSurface)
                .border(0.5.dp, FsCalendarTheme.GridBorder)
                .padding(vertical = 6.dp)
        ) {
            Spacer(modifier = Modifier.width(44.dp))
            days.forEach { d ->
                val isToday = d == today
                val isSelected = d == selectedDate
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectDate(d) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = d.format(dowFmt).uppercase(Locale.US),
                        style = FsCalendarTheme.MonoTime,
                        color = if (isToday) FsCalendarTheme.CrimsonSignal else FsCalendarTheme.TextSecondary
                    )
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isToday -> FsCalendarTheme.CrimsonSignal
                                    isSelected -> FsCalendarTheme.SentinelCyan.copy(alpha = 0.25f)
                                    else -> Color.Transparent
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = d.dayOfMonth.toString(),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isToday) Color.White else FsCalendarTheme.TextPrimary
                        )
                    }
                }
            }
        }

        // Sticky Top All-Day Event Banner
        val allDayPerDay = days.map { d -> FsCalendarTheme.eventsOnDate(events, d, zone).filter { it.isAllDay } }
        if (allDayPerDay.any { it.isNotEmpty() }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FsCalendarTheme.CardSurface.copy(alpha = 0.85f))
                    .border(0.5.dp, FsCalendarTheme.GridBorder)
                    .padding(vertical = 4.dp)
            ) {
                Box(modifier = Modifier.width(44.dp), contentAlignment = Alignment.Center) {
                    Text("ALL", style = FsCalendarTheme.MonoTime.copy(fontSize = 9.sp), color = FsCalendarTheme.TextSecondary)
                }
                allDayPerDay.forEach { dayAll ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 1.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        dayAll.take(2).forEach { ev ->
                            val acc = FsCalendarTheme.accentForCategory(ev.category)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(acc.copy(alpha = 0.25f))
                                    .clickable { onEventClick(ev) }
                                    .padding(horizontal = 3.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${ev.emojiPrefix} ${ev.title}",
                                    fontSize = 8.sp,
                                    color = FsCalendarTheme.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Scrollable 24-Hour Time Grid
        val scrollState = rememberScrollState(initial = 400)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                // Time Gutter
                Column(modifier = Modifier.width(44.dp)) {
                    for (h in 0..23) {
                        Box(
                            modifier = Modifier
                                .height(hourHeight)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = String.format(Locale.US, "%02d:00", h),
                                style = FsCalendarTheme.MonoTime.copy(fontSize = 9.sp),
                                color = FsCalendarTheme.TextSecondary,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }

                // Day Columns with Side-by-Side Collision Layout
                days.forEach { day ->
                    val timedEvents = FsCalendarTheme.eventsOnDate(events, day, zone).filter { !it.isAllDay }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(hourHeight * 24)
                            .border(0.5.dp, FsCalendarTheme.GridBorder)
                    ) {
                        // Hour gridlines + long-press quick-create
                        Column(modifier = Modifier.fillMaxSize()) {
                            for (h in 0..23) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(hourHeight)
                                        .border(0.25.dp, FsCalendarTheme.GridBorder.copy(alpha = 0.6f))
                                        .combinedClickable(
                                            onClick = { onSelectDate(day) },
                                            onLongClick = { onQuickCreateAtSlot(day, h) }
                                        )
                                )
                            }
                        }

                        // Timed event blocks with side-by-side overlap placement
                        val columns = assignCollisionColumns(timedEvents)
                        timedEvents.forEach { ev ->
                            val startZ = Instant.ofEpochMilli(ev.startMillis).atZone(zone)
                            val endZ = Instant.ofEpochMilli(ev.endMillis).atZone(zone)
                            val startMin = startZ.hour * 60 + startZ.minute
                            val durMin = ((ev.endMillis - ev.startMillis) / 60_000L).toInt().coerceIn(30, 1440 - startMin)
                            val topDp = hourHeight * (startMin / 60f)
                            val blockHeight = (hourHeight * (durMin / 60f)).coerceAtLeast(24.dp)

                            val (colIdx, totalCols) = columns[ev.id] ?: (0 to 1)
                            val acc = FsCalendarTheme.accentForCategory(ev.category)

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .offset(y = topDp)
                                    .height(blockHeight)
                                    .padding(horizontal = 1.dp)
                            ) {
                                if (colIdx > 0) Spacer(modifier = Modifier.weight(colIdx.toFloat()))
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(acc.copy(alpha = 0.25f))
                                        .border(1.dp, acc, RoundedCornerShape(6.dp))
                                        .clickable { onEventClick(ev) }
                                        .padding(3.dp)
                                ) {
                                    Text(
                                        text = "${ev.emojiPrefix} ${ev.title}",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = FsCalendarTheme.TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val trailing = totalCols - 1 - colIdx
                                if (trailing > 0) Spacer(modifier = Modifier.weight(trailing.toFloat()))
                            }
                        }

                        // Live Crimson Current Time Indicator Line on Today's Column
                        if (day == today) {
                            val nowMinutes = nowTime.hour * 60 + nowTime.minute
                            val lineY = hourHeight * (nowMinutes / 60f)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .offset(y = lineY),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(FsCalendarTheme.CrimsonSignal)
                                )
                                HorizontalDivider(
                                    color = FsCalendarTheme.CrimsonSignal,
                                    thickness = 1.5.dp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun assignCollisionColumns(events: List<FsEventEntity>): Map<String, Pair<Int, Int>> {
    val result = mutableMapOf<String, Pair<Int, Int>>()
    val sorted = events.sortedBy { it.startMillis }
    for (i in sorted.indices) {
        val current = sorted[i]
        val overlapping = sorted.filter { other ->
            other.startMillis < current.endMillis && other.endMillis > current.startMillis
        }
        val idx = overlapping.indexOfFirst { it.id == current.id }.coerceAtLeast(0)
        result[current.id] = idx to overlapping.size.coerceAtLeast(1)
    }
    return result
}
