package com.codelinecore.forgesentinel.fscalendar.widget

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarWidgetMetricsTest {
    @Test
    fun shortHubUsesSummaryWhileMinimumCalendarShowsDates() {
        assertNull(CalendarWidgetMetrics.calculate(198f, 56f, 6))
        val compact = CalendarWidgetMetrics.calculate(162f, 130f, 6)
        assertNotNull(compact)
        assertTrue(checkNotNull(compact).visibleLanes == 0)
    }

    @Test
    fun monthGridAndEventRowsStayInsideLauncherBounds() {
        for (width in 160..840 step 5) {
            for (height in 90..820 step 3) {
                for (weeks in 5..6) {
                    val size = CalendarWidgetMetrics.calculate(width.toFloat(), height.toFloat(), weeks)
                        ?: continue
                    val weekHeight = 1 + size.dateHeight + size.visibleLanes * size.eventHeight +
                        (if (size.showOverflow) size.overflowHeight else 0)
                    assertTrue(7 * size.columnWidth <= width)
                    assertTrue(size.weekdayHeight + weeks * weekHeight <= height)
                }
            }
        }
    }

    @Test
    fun expandingTheCalendarRevealsEventLanesWithoutStretchingText() {
        val compact = checkNotNull(CalendarWidgetMetrics.calculate(310f, 180f, 6))
        val tall = checkNotNull(CalendarWidgetMetrics.calculate(310f, 480f, 6))
        val tablet = checkNotNull(CalendarWidgetMetrics.calculate(760f, 760f, 5))
        assertTrue(compact.visibleLanes < tall.visibleLanes)
        assertTrue(tall.dateFontSize == tablet.dateFontSize)
        assertTrue(tall.eventFontSize == tablet.eventFontSize)
    }
}
