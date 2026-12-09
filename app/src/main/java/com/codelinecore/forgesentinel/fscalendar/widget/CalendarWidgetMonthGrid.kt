package com.codelinecore.forgesentinel.fscalendar.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.CalendarMonthLayout
import java.time.LocalDate

private val CalendarText = Color(0xFFF5F7FA)
private val CalendarMuted = Color(0xFFB2BED0)
private val AdjacentMonth = Color(0xFF98A6BA)
private val CalendarAccent = Color(0xFFFFA45B)
private val CalendarDivider = Color(0x557E8DA4)
private val Ink = Color(0xFF161A22)

@Composable
internal fun CalendarWidgetMonthGrid(
    month: CalendarMonthLayout.MonthGridData,
    today: LocalDate,
    size: DpSize
) {
    val metrics = CalendarWidgetMetrics.calculate(size.width.value, size.height.value, month.weeks.size)
    if (metrics == null) {
        val shownDays = month.weeks.flatMap { it.days }.filter { it.month == month.yearMonth.month }
        val activeDays = month.weeks.sumOf { week ->
            week.days.indices.count { index ->
                week.days[index].month == month.yearMonth.month && week.totalEventsPerCol[index] > 0
            }
        }
        Text(
            text = if (activeDays == 0) "${shownDays.size} days · No events" else
                if (activeDays == 1) "1 day with events" else "$activeDays days with events",
            modifier = GlanceModifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = calendarTextStyle(CalendarMuted, 11),
            maxLines = 1
        )
        return
    }

    val columnWidth = metrics.columnWidth.dp
    val gridWidth = columnWidth * 7
    val weekdayLabels = if (columnWidth >= 33.dp) {
        listOf("Sat", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri")
    } else CalendarMonthLayout.WEEKDAY_LETTERS

    Column(GlanceModifier.width(gridWidth).fillMaxHeight()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(metrics.weekdayHeight.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            weekdayLabels.forEachIndexed { index, label ->
                Box(GlanceModifier.width(columnWidth), contentAlignment = Alignment.Center) {
                    Text(
                        label,
                        style = calendarTextStyle(if (index == 0 || index == 6) CalendarAccent else CalendarMuted, 10, true),
                        maxLines = 1
                    )
                }
            }
        }

        month.weeks.forEach { week ->
            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                Spacer(GlanceModifier.fillMaxWidth().height(1.dp).background(CalendarDivider))
                Row(
                    modifier = GlanceModifier.fillMaxWidth().height(metrics.dateHeight.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    week.days.forEachIndexed { column, date ->
                        val isToday = date == today
                        val hasEvent = week.totalEventsPerCol[column] > 0
                        val ink = when {
                            isToday -> Ink
                            date.month != month.yearMonth.month -> AdjacentMonth
                            hasEvent && metrics.visibleLanes == 0 -> CalendarAccent
                            else -> CalendarText
                        }
                        Box(GlanceModifier.width(columnWidth), contentAlignment = Alignment.Center) {
                            val badgeSize = minOf(metrics.dateHeight - 1, 24).dp
                            Box(
                                modifier = if (isToday) {
                                    GlanceModifier.size(badgeSize).background(CalendarAccent).cornerRadius(badgeSize / 2)
                                } else GlanceModifier,
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    date.dayOfMonth.toString(),
                                    style = calendarTextStyle(ink, metrics.dateFontSize, isToday || hasEvent),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                val visibleSpans = week.spans.filter { it.lane < metrics.visibleLanes }
                visibleSpans.groupBy { it.lane }.toSortedMap().values.forEach { spans ->
                    CalendarWidgetEventLane(spans, columnWidth, metrics.eventHeight.dp, metrics.eventFontSize)
                }
                if (metrics.showOverflow) {
                    Row(GlanceModifier.fillMaxWidth().height(metrics.overflowHeight.dp)) {
                        week.days.indices.forEach { column ->
                            val hidden = week.totalEventsPerCol[column] -
                                visibleSpans.count { column in it.startCol..it.endCol }
                            Box(GlanceModifier.width(columnWidth), contentAlignment = Alignment.Center) {
                                if (hidden > 0) {
                                    Text("+$hidden", style = calendarTextStyle(CalendarMuted, 9), maxLines = 1)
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
private fun CalendarWidgetEventLane(
    spans: List<CalendarMonthLayout.PlacedEventSpan>,
    columnWidth: Dp,
    height: Dp,
    fontSize: Int
) {
    // A lane contains at most seven children, because each gap or span covers at least one column.
    Row(GlanceModifier.fillMaxWidth().height(height)) {
        var column = 0
        spans.sortedBy { it.startCol }.forEach { span ->
            if (span.startCol > column) {
                Spacer(GlanceModifier.width(columnWidth * (span.startCol - column)))
            }
            Box(
                modifier = GlanceModifier
                    .width(columnWidth * span.spanCols)
                    .fillMaxHeight()
                    .padding(
                        start = if (span.continuesLeft) 0.dp else 1.dp,
                        end = if (span.continuesRight) 0.dp else 1.dp,
                        bottom = 2.dp
                    )
            ) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .background(Color(span.pillColorArgb))
                        .cornerRadius(4.dp)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = span.displayLabel,
                        style = calendarTextStyle(Color(span.textColorArgb), fontSize, true),
                        maxLines = 1
                    )
                }
            }
            column = span.endCol + 1
        }
    }
}

private fun calendarTextStyle(color: Color, size: Int, bold: Boolean = false) = TextStyle(
    color = ColorProvider(color),
    fontSize = size.sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
)
