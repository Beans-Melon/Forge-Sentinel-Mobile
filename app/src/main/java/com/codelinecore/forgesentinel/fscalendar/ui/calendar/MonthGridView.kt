package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MONTH_BASE_PAGE = 500

@Composable
fun MonthGridView(
    selectedDate: LocalDate,
    events: List<FsEventEntity>,
    zone: ZoneId,
    onSelectDate: (LocalDate) -> Unit,
    onEventClick: (FsEventEntity) -> Unit,
    onQuickAddForDate: (LocalDate) -> Unit
) {
    val today = remember { LocalDate.now(zone) }
    val baseMonth = remember { YearMonth.from(today) }
    val targetOffset = ((selectedDate.year - baseMonth.year) * 12 + (selectedDate.monthValue - baseMonth.monthValue))
    val pagerState = rememberPagerState(initialPage = MONTH_BASE_PAGE + targetOffset, pageCount = { 1000 })

    LaunchedEffect(selectedDate.year, selectedDate.monthValue) {
        val desired = MONTH_BASE_PAGE + ((selectedDate.year - baseMonth.year) * 12 + (selectedDate.monthValue - baseMonth.monthValue))
        if (pagerState.currentPage != desired) {
            pagerState.animateScrollToPage(desired)
        }
    }

    val displayedMonth = baseMonth.plusMonths((pagerState.currentPage - MONTH_BASE_PAGE).toLong())
    val monthFmt = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US) }
    val dayHeaderFmt = remember { DateTimeFormatter.ofPattern("EEEE, dd MMM", Locale.US) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.US) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Month Header + Weekday Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = displayedMonth.format(monthFmt).uppercase(Locale.US),
                style = FsCalendarTheme.MonoBadge.copy(fontSize = 13.sp),
                color = FsCalendarTheme.TextPrimary
            )
            Text(
                text = "Swipe ◀ ▶",
                style = FsCalendarTheme.MonoTime,
                color = FsCalendarTheme.TextSecondary
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(FsCalendarTheme.CardSurface)
                .border(0.5.dp, FsCalendarTheme.GridBorder)
                .padding(vertical = 6.dp)
        ) {
            listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT").forEach { dow ->
                Text(
                    text = dow,
                    style = FsCalendarTheme.MonoTime,
                    color = FsCalendarTheme.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Swipeable Full-Bleed Month Grid
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            val ym = baseMonth.plusMonths((page - MONTH_BASE_PAGE).toLong())
            val firstDay = ym.atDay(1)
            val leadingOffset = firstDay.dayOfWeek.value % 7 // Sunday = 0
            val gridStart = firstDay.minusDays(leadingOffset.toLong())

            Column(modifier = Modifier.fillMaxSize()) {
                for (week in 0 until 6) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        for (col in 0 until 7) {
                            val cellDate = gridStart.plusDays((week * 7 + col).toLong())
                            val inMonth = cellDate.month == ym.month
                            val isToday = cellDate == today
                            val isSelected = cellDate == selectedDate
                            val dayEvents = FsCalendarTheme.eventsOnDate(events, cellDate, zone)

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .background(
                                        when {
                                            isSelected -> FsCalendarTheme.SentinelCyan.copy(alpha = 0.12f)
                                            inMonth -> FsCalendarTheme.BgObsidian
                                            else -> FsCalendarTheme.CardSurface.copy(alpha = 0.45f)
                                        }
                                    )
                                    .border(
                                        width = if (isSelected) 1.dp else 0.5.dp,
                                        color = if (isSelected) FsCalendarTheme.SentinelCyan else FsCalendarTheme.GridBorder
                                    )
                                    .clickable { onSelectDate(cellDate) }
                                    .padding(horizontal = 2.dp, vertical = 3.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxSize()) {
                                    // Date number
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(if (isToday) FsCalendarTheme.CrimsonSignal else Color.Transparent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = cellDate.dayOfMonth.toString(),
                                            fontSize = 11.sp,
                                            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = when {
                                                isToday -> Color.White
                                                inMonth -> FsCalendarTheme.TextPrimary
                                                else -> FsCalendarTheme.SlateMuted
                                            }
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(2.dp))

                                    // Up to 2 spanning event bars + overflow pill
                                    val visible = dayEvents.take(2)
                                    visible.forEach { ev ->
                                        val accent = FsCalendarTheme.accentForCategory(ev.category)
                                        val evStartD = FsCalendarTheme.localDateOf(ev.startMillis, zone)
                                        val evEndD = FsCalendarTheme.localDateOf((ev.endMillis - 1L).coerceAtLeast(ev.startMillis), zone)
                                        val isStart = cellDate == evStartD
                                        val isEnd = cellDate == evEndD
                                        val shape = RoundedCornerShape(
                                            topStart = if (isStart) 4.dp else 0.dp,
                                            bottomStart = if (isStart) 4.dp else 0.dp,
                                            topEnd = if (isEnd) 4.dp else 0.dp,
                                            bottomEnd = if (isEnd) 4.dp else 0.dp
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 1.dp)
                                                .clip(shape)
                                                .background(accent.copy(alpha = 0.24f))
                                                .padding(horizontal = 2.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = if (isStart || col == 0) "${ev.emojiPrefix} ${ev.title}" else " ",
                                                color = FsCalendarTheme.TextPrimary,
                                                fontSize = 8.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Clip
                                            )
                                        }
                                    }
                                    if (dayEvents.size > 2) {
                                        Text(
                                            text = "+${dayEvents.size - 2} more",
                                            style = FsCalendarTheme.MonoTime.copy(fontSize = 8.sp),
                                            color = FsCalendarTheme.SentinelCyan,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Inline Day Agenda Drawer below Month Grid
        val selectedDayEvents = remember(events, selectedDate) {
            FsCalendarTheme.eventsOnDate(events, selectedDate, zone)
        }
        AnimatedVisibility(visible = true) {
            Surface(
                color = FsCalendarTheme.CardSurface,
                border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 210.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = selectedDate.format(dayHeaderFmt).uppercase(Locale.US),
                            style = FsCalendarTheme.MonoBadge,
                            color = FsCalendarTheme.SentinelCyan
                        )
                        TextButton(onClick = { onQuickAddForDate(selectedDate) }) {
                            Text("+ Add", color = FsCalendarTheme.SentinelCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    HorizontalDivider(color = FsCalendarTheme.GridBorder)
                    if (selectedDayEvents.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No events scheduled • Tap + Add to create one",
                                color = FsCalendarTheme.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 6.dp)
                        ) {
                            items(selectedDayEvents, key = { it.id }) { ev ->
                                val accent = FsCalendarTheme.accentForCategory(ev.category)
                                val timeStr = if (ev.isAllDay) "ALL DAY" else {
                                    "${Instant.ofEpochMilli(ev.startMillis).atZone(zone).format(timeFmt)}–${Instant.ofEpochMilli(ev.endMillis).atZone(zone).format(timeFmt)}"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(FsCalendarTheme.BgObsidian)
                                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                        .clickable { onEventClick(ev) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(ev.emojiPrefix, fontSize = 16.sp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = ev.title,
                                            color = FsCalendarTheme.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (ev.location.isNotBlank()) {
                                            Text(ev.location, color = FsCalendarTheme.TextSecondary, fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                    Text(
                                        text = timeStr,
                                        style = FsCalendarTheme.MonoTime,
                                        color = accent
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
