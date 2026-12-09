package com.codelinecore.forgesentinel.fscalendar.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.codelinecore.forgesentinel.WidgetAppearancePrefs
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.CalendarMonthLayout
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.FsCalendarActivity
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class CalendarWidgetData(
    val events: List<FsEventEntity>,
    val zone: ZoneId,
    val today: LocalDate
)

internal suspend fun loadCalendarWidgetData(context: Context): CalendarWidgetData {
    val dao = FsCalendarDatabase.getInstance(context).dao()
    val events = runCatching { dao.getAllEventsOnce() }.getOrDefault(emptyList())
    val settings = runCatching { dao.getSettingsOnce() }.getOrNull() ?: CalendarSettingsEntity()
    val zone = runCatching { ZoneId.of(settings.baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
    val today = LocalDate.now(zone)
    return CalendarWidgetData(events = events, zone = zone, today = today)
}

/**
 * Reusable full-height spanning Month Calendar widget body used by both
 * [FsCalendarGlanceWidget] and [com.codelinecore.forgesentinel.FsHubWidget].
 */
@Composable
internal fun FsSpanningCalendarWidgetBody(
    context: Context,
    data: CalendarWidgetData,
    monthOffset: Int,
    gridSizeDp: DpSize,
    onPrevMonth: Action,
    onNextMonth: Action,
    onResetToday: Action,
    openCalendarIntent: Intent,
    quickAddIntent: Intent,
    compactHeader: Boolean = false
) {
    val displayedMonth = YearMonth.from(data.today).plusMonths(monthOffset.toLong())
    val monthOnlyFmt = DateTimeFormatter.ofPattern("MMMM", Locale.US)
    val monthYearFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)
    val headerTitle = if (displayedMonth.year == data.today.year) {
        displayedMonth.format(monthOnlyFmt)
    } else {
        displayedMonth.format(monthYearFmt)
    }

    val gridData = CalendarMonthLayout.buildMonthGrid(displayedMonth, data.events, data.zone)
    val gridBitmap = CalendarWidgetBitmapRenderer.renderMonthGridBitmap(
        context = context,
        gridData = gridData,
        today = data.today,
        gridSizeDp = gridSizeDp
    )

    val headerHeight = if (compactHeader) 36.dp else 44.dp
    val titleFontSize = if (compactHeader) 15.sp else 17.sp
    val chevronBoxSize = if (compactHeader) 28.dp else 34.dp
    val addPillWidth = if (compactHeader) 40.dp else 46.dp
    val addPillHeight = if (compactHeader) 26.dp else 30.dp

    Column(modifier = GlanceModifier.fillMaxSize()) {
        // Header Bar: "December       ‹    ›    [ + ]"
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(headerHeight)
                .padding(
                    start = if (compactHeader) 6.dp else 16.dp,
                    end = if (compactHeader) 4.dp else 12.dp,
                    top = if (compactHeader) 2.dp else 6.dp,
                    bottom = 2.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = headerTitle,
                style = TextStyle(
                    color = ColorProvider(Color(0xFFF5F7FA)),
                    fontSize = titleFontSize,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1,
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(onResetToday)
            )

            // Previous Month "<"
            Box(
                modifier = GlanceModifier
                    .size(chevronBoxSize)
                    .cornerRadius(17.dp)
                    .clickable(onPrevMonth),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "‹",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF94A3B8)),
                        fontSize = if (compactHeader) 19.sp else 22.sp,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                )
            }

            Spacer(modifier = GlanceModifier.width(4.dp))

            // Next Month ">"
            Box(
                modifier = GlanceModifier
                    .size(chevronBoxSize)
                    .cornerRadius(17.dp)
                    .clickable(onNextMonth),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "›",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF94A3B8)),
                        fontSize = if (compactHeader) 19.sp else 22.sp,
                        fontWeight = FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                )
            }

            Spacer(modifier = GlanceModifier.width(8.dp))

            // Rounded Pill "+" Quick-Add Button
            Box(
                modifier = GlanceModifier
                    .width(addPillWidth)
                    .height(addPillHeight)
                    .background(ColorProvider(Color(0xFFA8C7FA)))
                    .cornerRadius(15.dp)
                    .clickable(actionStartActivity(quickAddIntent)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF0B0D10)),
                        fontSize = if (compactHeader) 18.sp else 20.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                )
            }
        }

        // Full-Bleed Spanning Month Grid (Single lightweight clickable Image — zero Binder IPC bloat)
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .defaultWeight()
                .padding(bottom = if (compactHeader) 2.dp else 6.dp)
                .clickable(actionStartActivity(openCalendarIntent))
        ) {
            Image(
                provider = ImageProvider(gridBitmap),
                contentDescription = headerTitle,
                contentScale = ContentScale.FillBounds,
                modifier = GlanceModifier.fillMaxSize()
            )
        }
    }
}

class FsCalendarGlanceWidget : GlanceAppWidget() {

    companion object {
        val KEY_MONTH_OFFSET = intPreferencesKey("fs_cal_month_offset")
        private val HEADER_HEIGHT_DP = 44.dp
    }

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    // SizeMode.Single emits a single RemoteViews per update so full-screen / tablet sizes never exceed Android's 1 MB Binder IPC cap
    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = loadCalendarWidgetData(context)

        val calOpacity = WidgetAppearancePrefs.getCalendarOpacity(context)
        val borderColor = WidgetAppearancePrefs.withOpacity(Color(0xFF2A313D), calOpacity)
        val surfaceColor = WidgetAppearancePrefs.withOpacity(Color(0xFF1A1F2B), calOpacity)

        val openCalendarIntent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val quickAddIntent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(FsCalendarActivity.EXTRA_QUICK_ADD, true)
        }

        provideContent {
            val prefs = currentState<Preferences>()
            val monthOffset = prefs[KEY_MONTH_OFFSET] ?: 0
            val widgetSize = LocalSize.current
            val gridWidthDp = (widgetSize.width - 4.dp).coerceAtLeast(180.dp)
            val gridHeightDp = (widgetSize.height - HEADER_HEIGHT_DP - 10.dp).coerceAtLeast(140.dp)

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(borderColor))
                    .cornerRadius(24.dp)
                    .padding(1.dp)
            ) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(surfaceColor))
                        .cornerRadius(23.dp)
                ) {
                    FsSpanningCalendarWidgetBody(
                        context = context,
                        data = data,
                        monthOffset = monthOffset,
                        gridSizeDp = DpSize(gridWidthDp, gridHeightDp),
                        onPrevMonth = actionRunCallback<FsCalPrevMonthAction>(),
                        onNextMonth = actionRunCallback<FsCalNextMonthAction>(),
                        onResetToday = actionRunCallback<FsCalResetTodayAction>(),
                        openCalendarIntent = openCalendarIntent,
                        quickAddIntent = quickAddIntent,
                        compactHeader = false
                    )
                }
            }
        }
    }
}

class FsCalPrevMonthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                val cur = this[FsCalendarGlanceWidget.KEY_MONTH_OFFSET] ?: 0
                this[FsCalendarGlanceWidget.KEY_MONTH_OFFSET] = (cur - 1).coerceAtLeast(-60)
            }
        }
        FsCalendarGlanceWidget().update(context, glanceId)
    }
}

class FsCalNextMonthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                val cur = this[FsCalendarGlanceWidget.KEY_MONTH_OFFSET] ?: 0
                this[FsCalendarGlanceWidget.KEY_MONTH_OFFSET] = (cur + 1).coerceAtMost(60)
            }
        }
        FsCalendarGlanceWidget().update(context, glanceId)
    }
}

class FsCalResetTodayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[FsCalendarGlanceWidget.KEY_MONTH_OFFSET] = 0
            }
        }
        FsCalendarGlanceWidget().update(context, glanceId)
    }
}
