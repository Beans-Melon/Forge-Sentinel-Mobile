package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MONTH_BASE_PAGE = 500
private val GridLineColor = Color(0xFF2A313D)
private val TodayBadgeColor = Color(0xFFA8C7FA)
private val AddPillBg = Color(0xFFA8C7FA)
private val AddPillInk = Color(0xFF0B0D10)
private val SurfaceCanvas = Color(0xFF14181F)

@Composable
fun MonthGridView(
    selectedDate: LocalDate,
    events: List<FsEventEntity>,
    zone: ZoneId,
    onSelectDate: (LocalDate) -> Unit,
    onEventClick: (FsEventEntity) -> Unit,
    onQuickAddForDate: (LocalDate) -> Unit
) {
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now(zone) }
    val baseMonth = remember { YearMonth.from(today) }
    val targetOffset = ((selectedDate.year - baseMonth.year) * 12 + (selectedDate.monthValue - baseMonth.monthValue))
    val pagerState = rememberPagerState(initialPage = MONTH_BASE_PAGE + targetOffset, pageCount = { 1000 })

    var dayPopupDate by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(selectedDate.year, selectedDate.monthValue) {
        val desired = MONTH_BASE_PAGE + ((selectedDate.year - baseMonth.year) * 12 + (selectedDate.monthValue - baseMonth.monthValue))
        if (pagerState.currentPage != desired) {
            pagerState.animateScrollToPage(desired)
        }
    }

    val displayedMonth = baseMonth.plusMonths((pagerState.currentPage - MONTH_BASE_PAGE).toLong())
    val monthOnlyFmt = remember { DateTimeFormatter.ofPattern("MMMM", Locale.US) }
    val monthYearFmt = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US) }
    val dayHeaderFmt = remember { DateTimeFormatter.ofPattern("EEEE, dd MMM yyyy", Locale.US) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.US) }

    val headerTitle = if (displayedMonth.year == today.year) {
        displayedMonth.format(monthOnlyFmt)
    } else {
        displayedMonth.format(monthYearFmt)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SurfaceCanvas)
    ) {
        // Clean Material-Obsidian Month Header: "December   <   >   [ + ]"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = headerTitle,
                color = FsCalendarTheme.TextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        onSelectDate(today)
                        scope.launch { pagerState.animateScrollToPage(MONTH_BASE_PAGE) }
                    }
            )
            // Previous month chevron
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable {
                        if (pagerState.currentPage > 0) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("‹", color = FsCalendarTheme.TextSecondary, fontSize = 24.sp, fontWeight = FontWeight.Normal)
            }
            Spacer(modifier = Modifier.width(6.dp))
            // Next month chevron
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable {
                        if (pagerState.currentPage < 999) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("›", color = FsCalendarTheme.TextSecondary, fontSize = 24.sp, fontWeight = FontWeight.Normal)
            }
            Spacer(modifier = Modifier.width(10.dp))
            // Rounded "+" quick-add pill button
            Box(
                modifier = Modifier
                    .width(50.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(AddPillBg)
                    .clickable { onQuickAddForDate(selectedDate) },
                contentAlignment = Alignment.Center
            ) {
                Text("+", color = AddPillInk, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Weekday Header Row (S S M T W T F)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        ) {
            CalendarMonthLayout.WEEKDAY_LETTERS.forEach { letter ->
                Text(
                    text = letter,
                    color = FsCalendarTheme.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        HorizontalDivider(thickness = 0.75.dp, color = GridLineColor)

        // Full-Height Swipeable Spanning Month Grid
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            val ym = baseMonth.plusMonths((page - MONTH_BASE_PAGE).toLong())
            val monthGrid = remember(ym, events, zone) {
                CalendarMonthLayout.buildMonthGrid(ym, events, zone)
            }

            Column(modifier = Modifier.fillMaxSize()) {
                monthGrid.weeks.forEachIndexed { weekIdx, weekLayout ->
                    if (weekIdx > 0) {
                        HorizontalDivider(thickness = 0.75.dp, color = GridLineColor)
                    }
                    MonthWeekRow(
                        weekLayout = weekLayout,
                        displayedMonth = ym,
                        today = today,
                        selectedDate = selectedDate,
                        onDayClick = { date ->
                            onSelectDate(date)
                            dayPopupDate = date
                        },
                        onEventClick = onEventClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                }
            }
        }
    }

    // Sleek Day Agenda Popup when user taps any date cell (keeps the month grid full-height & uncluttered)
    dayPopupDate?.let { date ->
        val dayEvents = remember(events, date, zone) {
            FsCalendarTheme.eventsOnDate(events, date, zone)
        }
        Dialog(onDismissRequest = { dayPopupDate = null }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = FsCalendarTheme.CardSurface,
                border = BorderStroke(1.dp, GridLineColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = date.format(dayHeaderFmt),
                            color = FsCalendarTheme.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(
                            onClick = {
                                dayPopupDate = null
                                onQuickAddForDate(date)
                            }
                        ) {
                            Text("+ Add", color = TodayBadgeColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    HorizontalDivider(color = GridLineColor)
                    if (dayEvents.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No events scheduled • Tap + Add",
                                color = FsCalendarTheme.TextSecondary,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .padding(top = 10.dp)
                                .heightIn(max = 320.dp)
                        ) {
                            items(dayEvents, key = { it.id }) { ev ->
                                val (bgArgb, fgArgb) = CalendarMonthLayout.pillColorsForEvent(ev)
                                val timeStr = if (ev.isAllDay) "ALL DAY" else {
                                    "${Instant.ofEpochMilli(ev.startMillis).atZone(zone).format(timeFmt)}–${Instant.ofEpochMilli(ev.endMillis).atZone(zone).format(timeFmt)}"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(FsCalendarTheme.BgObsidian)
                                        .border(1.dp, Color(bgArgb).copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            dayPopupDate = null
                                            onEventClick(ev)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(Color(bgArgb))
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(ev.emojiPrefix, fontSize = 15.sp)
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
                                            Text(
                                                text = ev.location,
                                                color = FsCalendarTheme.TextSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = timeStr,
                                        style = FsCalendarTheme.MonoTime,
                                        color = Color(bgArgb)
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

@Composable
private fun MonthWeekRow(
    weekLayout: CalendarMonthLayout.WeekRowLayout,
    displayedMonth: YearMonth,
    today: LocalDate,
    selectedDate: LocalDate,
    onDayClick: (LocalDate) -> Unit,
    onEventClick: (FsEventEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val colWidth = maxWidth / 7
        val rowHeight = maxHeight
        val dateHeaderHeight = 22.dp
        val laneHeight = 16.dp
        val laneGap = 2.dp
        val laneStep = laneHeight + laneGap
        val availableForLanes = (rowHeight - dateHeaderHeight - 2.dp).coerceAtLeast(0.dp)
        val maxLanes = (availableForLanes / laneStep).toInt().coerceIn(1, 6)

        // Layer 1: 7 day columns with crisp vertical grid borders & date numbers
        Row(modifier = Modifier.fillMaxSize()) {
            weekLayout.days.forEachIndexed { colIdx, cellDate ->
                val inMonth = cellDate.month == displayedMonth.month
                val isToday = cellDate == today
                val isSelected = cellDate == selectedDate && !isToday

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(
                            if (isSelected) Color(0xFF1E2633) else Color.Transparent
                        )
                        .clickable { onDayClick(cellDate) }
                ) {
                    // Right vertical grid divider
                    if (colIdx < 6) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(0.75.dp)
                                .fillMaxHeight()
                                .background(GridLineColor)
                        )
                    }

                    // Centered Day Number at top of cell
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 2.dp)
                            .size(19.dp)
                            .clip(CircleShape)
                            .background(if (isToday) TodayBadgeColor else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cellDate.dayOfMonth.toString(),
                            fontSize = 11.sp,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                            color = when {
                                isToday -> AddPillInk
                                inMonth -> FsCalendarTheme.TextPrimary
                                else -> FsCalendarTheme.SlateMuted
                            },
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Layer 2: Continuous Multi-Day Spanning Event Bars & Stacked Daily Pills
        val visibleSpans = weekLayout.spans.filter { it.lane < maxLanes }
        visibleSpans.forEach { span ->
            val leftInset = if (span.continuesLeft) 0.dp else 1.5.dp
            val rightInset = if (span.continuesRight) 0.dp else 1.5.dp
            val barWidth = (colWidth * span.spanCols - leftInset - rightInset).coerceAtLeast(10.dp)
            val xOffset = colWidth * span.startCol + leftInset
            val yOffset = dateHeaderHeight + laneStep * span.lane

            val pillShape = RoundedCornerShape(
                topStart = if (span.continuesLeft) 0.dp else 4.dp,
                bottomStart = if (span.continuesLeft) 0.dp else 4.dp,
                topEnd = if (span.continuesRight) 0.dp else 4.dp,
                bottomEnd = if (span.continuesRight) 0.dp else 4.dp
            )

            Box(
                modifier = Modifier
                    .offset(x = xOffset, y = yOffset)
                    .width(barWidth)
                    .height(laneHeight)
                    .clip(pillShape)
                    .background(Color(span.pillColorArgb))
                    .clickable { onEventClick(span.event) }
                    .padding(horizontal = 3.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = span.displayLabel,
                    color = Color(span.textColorArgb),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Clip
                )
            }
        }

        // Layer 3: Overflow "+N" indicator per column if hidden events exist
        for (col in 0 until 7) {
            val shownInCol = visibleSpans.count { col in it.startCol..it.endCol }
            val hidden = weekLayout.totalEventsPerCol[col] - shownInCol
            if (hidden > 0) {
                val yOverflow = dateHeaderHeight + laneStep * maxLanes
                if (yOverflow + 10.dp <= rowHeight) {
                    Text(
                        text = "+$hidden",
                        color = FsCalendarTheme.TextSecondary,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .offset(x = colWidth * col + 3.dp, y = yOverflow - 1.dp)
                    )
                }
            }
        }
    }
}
