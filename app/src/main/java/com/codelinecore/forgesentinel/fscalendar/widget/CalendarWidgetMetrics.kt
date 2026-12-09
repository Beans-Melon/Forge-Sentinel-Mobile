package com.codelinecore.forgesentinel.fscalendar.widget

import kotlin.math.floor

internal data class CalendarWidgetMetrics(
    val columnWidth: Int,
    val weekdayHeight: Int,
    val dateHeight: Int,
    val dateFontSize: Int,
    val eventHeight: Int,
    val eventFontSize: Int,
    val visibleLanes: Int,
    val overflowHeight: Int,
    val showOverflow: Boolean
) {
    companion object {
        fun calculate(width: Float, height: Float, weekCount: Int): CalendarWidgetMetrics? {
            val columnWidth = floor(width / 7).toInt()
            val weekdayHeight = if (columnWidth >= 33) 22 else 17
            val rowHeight = floor((height - weekdayHeight) / weekCount).toInt()
            if (columnWidth < 19 || rowHeight < 17) return null

            val dateHeight = when {
                rowHeight >= 56 -> 27
                rowHeight >= 37 -> 22
                else -> 16
            }
            val dateFontSize = if (dateHeight >= 22) 13 else 11
            val eventHeight = if (rowHeight >= 66) 18 else 15
            val eventFontSize = if (eventHeight == 18) 11 else 9
            val overflowHeight = 13
            val available = rowHeight - dateHeight - 1 // Week divider.
            val visibleLanes = (available / eventHeight).coerceIn(0, 3)

            return CalendarWidgetMetrics(
                columnWidth, weekdayHeight, dateHeight, dateFontSize, eventHeight, eventFontSize,
                visibleLanes, overflowHeight,
                showOverflow = visibleLanes > 0 && available - visibleLanes * eventHeight >= overflowHeight
            )
        }
    }
}
