package com.codelinecore.forgesentinel.fscalendar.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.unit.DpSize
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.CalendarMonthLayout
import java.time.LocalDate
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the full-height spanning Month Grid (weekday letters, hairline cell dividers,
 * day numbers, Today circular pill, continuous multi-day spanning event bars with full-color
 * Android emojis, stacked daily pills, and +N overflow badges) into a crisp ARGB_8888 Bitmap
 * for [FsCalendarGlanceWidget].
 */
object CalendarWidgetBitmapRenderer {

    private const val COLOR_GRID_LINE = 0xFF2A313D.toInt()
    private const val COLOR_WEEKDAY_TEXT = 0xFF94A3B8.toInt()
    private const val COLOR_DAY_IN_MONTH = 0xFFE2E8F0.toInt()
    private const val COLOR_DAY_OUT_MONTH = 0xFF64748B.toInt()
    private const val COLOR_TODAY_BG = 0xFFA8C7FA.toInt()
    private const val COLOR_TODAY_TEXT = 0xFF0B0D10.toInt()
    private const val COLOR_OVERFLOW_TEXT = 0xFF94A3B8.toInt()

    // Fraction of total grid bitmap height reserved for the weekday letter row
    const val WEEKDAY_HEADER_DP = 18f

    fun renderMonthGridBitmap(
        context: Context,
        gridData: CalendarMonthLayout.MonthGridData,
        today: LocalDate,
        gridSizeDp: DpSize
    ): Bitmap {
        val rawDensity = context.resources.displayMetrics.density.coerceIn(1.25f, 3.0f)
        val wDp = gridSizeDp.width.value.coerceIn(160f, 900f)
        val hDp = gridSizeDp.height.value.coerceIn(130f, 1000f)

        // Strict IPC-safe pixel budget (~180k px = ~720 KB ARGB_8888) so Android's 1 MB Binder
        // transaction buffer NEVER rejects the widget even at full-screen 5x7 / Tablet sizes.
        var scale = rawDensity.coerceAtMost(2.0f)
        val maxPixels = 180_000f
        val estPixels = (wDp * scale) * (hDp * scale)
        if (estPixels > maxPixels) {
            scale *= kotlin.math.sqrt(maxPixels / estPixels)
        }

        val widthPx = (wDp * scale).roundToInt().coerceAtLeast(220)
        val heightPx = (hDp * scale).roundToInt().coerceAtLeast(180)
        val dp = scale

        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val colW = widthPx / 7f
        val weekdayH = (WEEKDAY_HEADER_DP * dp).coerceAtLeast(16f)
        val weekCount = gridData.weeks.size.coerceAtLeast(5)
        val rowH = (heightPx - weekdayH) / weekCount.toFloat()

        // Paints
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_GRID_LINE
            strokeWidth = (0.85f * dp).coerceAtLeast(1f)
            style = Paint.Style.STROKE
        }

        val weekdayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_WEEKDAY_TEXT
            textSize = 10.5f * dp
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10.8f * dp
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val todayCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TODAY_BG
            style = Paint.Style.FILL
        }

        val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 8.8f * dp
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val overflowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_OVERFLOW_TEXT
            textSize = 8.0f * dp
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        // 1. Weekday Header Row (S S M T W T F)
        val weekdayBaseline = weekdayH * 0.68f
        CalendarMonthLayout.WEEKDAY_LETTERS.forEachIndexed { col, letter ->
            val cx = col * colW + colW * 0.5f
            canvas.drawText(letter, cx, weekdayBaseline, weekdayPaint)
        }

        // Top horizontal grid line below weekday headers
        canvas.drawLine(0f, weekdayH, widthPx.toFloat(), weekdayH, linePaint)

        // 2. Vertical column dividers spanning all week rows
        for (col in 1 until 7) {
            val x = col * colW
            canvas.drawLine(x, weekdayH, x, heightPx.toFloat(), linePaint)
        }

        // 3. Week rows: horizontal divider, day numbers, today badge, spanning event bars
        val dateHeaderH = 19.5f * dp
        val laneH = 13.5f * dp
        val laneGap = 1.8f * dp
        val laneStep = laneH + laneGap
        val availableLaneH = (rowH - dateHeaderH - 2f * dp).coerceAtLeast(0f)
        val maxLanes = (availableLaneH / laneStep).toInt().coerceIn(1, 6)
        val cornerR = 3.5f * dp

        val rect = RectF()
        val path = Path()

        gridData.weeks.forEachIndexed { wIdx, weekLayout ->
            val rowTop = weekdayH + wIdx * rowH

            // Horizontal divider between weeks
            if (wIdx > 0) {
                canvas.drawLine(0f, rowTop, widthPx.toFloat(), rowTop, linePaint)
            }

            // Day numbers
            val circleRadius = 8.2f * dp
            val circleCy = rowTop + 10.2f * dp
            val dayTextOffset = -(dayPaint.descent() + dayPaint.ascent()) * 0.5f

            weekLayout.days.forEachIndexed { col, date ->
                val cx = col * colW + colW * 0.5f
                val inMonth = date.month == gridData.yearMonth.month
                val isToday = date == today

                if (isToday) {
                    canvas.drawCircle(cx, circleCy, circleRadius, todayCirclePaint)
                    dayPaint.color = COLOR_TODAY_TEXT
                    dayPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                } else {
                    dayPaint.color = if (inMonth) COLOR_DAY_IN_MONTH else COLOR_DAY_OUT_MONTH
                    dayPaint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                }
                canvas.drawText(date.dayOfMonth.toString(), cx, circleCy + dayTextOffset, dayPaint)
            }

            // Spanning event bars & stacked single-day pills
            val visibleSpans = weekLayout.spans.filter { it.lane < maxLanes }
            val pillTextOffset = -(pillTextPaint.descent() + pillTextPaint.ascent()) * 0.5f

            for (span in visibleSpans) {
                val leftInset = if (span.continuesLeft) 0f else 1.5f * dp
                val rightInset = if (span.continuesRight) 0f else 1.5f * dp
                val left = span.startCol * colW + leftInset
                val right = (span.endCol + 1) * colW - rightInset
                val top = rowTop + dateHeaderH + span.lane * laneStep
                val bottom = min(top + laneH, rowTop + rowH - 1f * dp)
                if (bottom <= top + 2f) continue

                rect.set(left, top, right, bottom)
                val rLeft = if (span.continuesLeft) 0f else cornerR
                val rRight = if (span.continuesRight) 0f else cornerR
                val radii = floatArrayOf(
                    rLeft, rLeft,
                    rRight, rRight,
                    rRight, rRight,
                    rLeft, rLeft
                )

                path.reset()
                path.addRoundRect(rect, radii, Path.Direction.CW)
                pillBgPaint.color = span.pillColorArgb
                canvas.drawPath(path, pillBgPaint)

                // Draw clipped event title + emoji inside the pill
                val saveCount = canvas.save()
                canvas.clipRect(rect.left + 2f * dp, rect.top, rect.right - 1.5f * dp, rect.bottom)
                pillTextPaint.color = span.textColorArgb
                val textY = (rect.top + rect.bottom) * 0.5f + pillTextOffset
                canvas.drawText(span.displayLabel, rect.left + 2.5f * dp, textY, pillTextPaint)
                canvas.restoreToCount(saveCount)
            }

            // Overflow "+N" indicators per column if any events were clipped
            val overflowY = rowTop + dateHeaderH + maxLanes * laneStep + 7.5f * dp
            if (overflowY <= rowTop + rowH - 1f * dp) {
                for (col in 0 until 7) {
                    val shown = visibleSpans.count { col in it.startCol..it.endCol }
                    val hidden = weekLayout.totalEventsPerCol[col] - shown
                    if (hidden > 0) {
                        canvas.drawText("+$hidden", col * colW + 3f * dp, overflowY, overflowPaint)
                    }
                }
            }
        }

        return bitmap
    }
}
