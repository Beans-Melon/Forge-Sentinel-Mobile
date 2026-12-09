package com.codelinecore.forgesentinel

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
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
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.codelinecore.forgesentinel.budget.BudgetDatabase
import com.codelinecore.forgesentinel.budget.BudgetPreferences
import com.codelinecore.forgesentinel.budget.WidgetQuickAddBudgetActivity
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.FsCalendarActivity
import com.codelinecore.forgesentinel.fscalendar.widget.CalendarWidgetData
import com.codelinecore.forgesentinel.fscalendar.widget.FsSpanningCalendarWidgetBody
import com.codelinecore.forgesentinel.fscalendar.widget.loadCalendarWidgetData
import com.codelinecore.forgesentinel.notebook.NotebookDatabase
import com.codelinecore.forgesentinel.notebook.NotebookEntryEntity
import com.codelinecore.forgesentinel.notebook.WidgetQuickAddNotebookActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val HubBg = Color(0xFF14181F)
private val HubChip = Color(0xFF1E242E)
private val HubBorder = Color(0xFF2A313D)
private val HubText = Color(0xFFF5F7FA)
private val HubMuted = Color(0xFF94A3B8)
private val HubOrange = Color(0xFFFF6B00)
private val HubCyan = Color(0xFF38BDF8)

internal data class HubWidgetData(
    val calendar: CalendarWidgetData,
    val currency: String,
    val limit: Double,
    val spent: Double,
    val budgetHidden: Boolean,
    val notes: List<NotebookEntryEntity>,
    val bible: DailyBibleVerse
)

internal suspend fun loadHubWidgetData(context: Context): HubWidgetData {
    val budget = BudgetPreferences(context)
    val (start, end) = BudgetPreferences.currentMonthRange()
    val transactions = runCatching {
        BudgetDatabase.getInstance(context).transactionDao().getForRange(start, end)
    }.getOrDefault(emptyList())
    val notes = runCatching {
        NotebookDatabase.getInstance(context).entryDao().getWidgetEntries(4)
    }.getOrDefault(emptyList())
    return HubWidgetData(
        loadCalendarWidgetData(context), budget.getCurrency(), budget.getMonthlyLimit(),
        transactions.filter { !it.isIncome }.sumOf { it.amount },
        budget.isWidgetBalanceHidden(), notes, loadDailyBibleVerse(context)
    )
}

internal fun hubPageLabel(key: String, compact: Boolean = false): String = when (key) {
    WidgetAppearancePrefs.WIDGET_CALENDAR -> if (compact) "Cal" else "Calendar"
    WidgetAppearancePrefs.WIDGET_BUDGET -> "Budget"
    WidgetAppearancePrefs.WIDGET_NOTEBOOK -> if (compact) "Notes" else "Notebook"
    WidgetAppearancePrefs.WIDGET_BIBLE -> "Bible"
    else -> key
}

class FsHubWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FsHubWidget()
}

class FsHubWidget : GlanceAppWidget() {

    companion object {
        val KEY_ACTIVE_INDEX = intPreferencesKey("hub_active_page_index")
        val KEY_CAL_MONTH_OFFSET = intPreferencesKey("hub_cal_month_offset")
        val PARAM_DELTA = ActionParameters.Key<Int>("hub_delta")
        val PARAM_TARGET_INDEX = ActionParameters.Key<Int>("hub_target_index")
        val PARAM_DOUBLE_TAP = ActionParameters.Key<Boolean>("hub_double_tap")
        val PARAM_CAL_DELTA = ActionParameters.Key<Int>("hub_cal_delta")
    }

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val order = WidgetAppearancePrefs.getHubOrder(context)
        val opacity = WidgetAppearancePrefs.getHubOpacity(context)
        val surfaceBg = WidgetAppearancePrefs.withOpacity(HubBg, opacity)
        val borderBg = WidgetAppearancePrefs.withOpacity(HubBorder, opacity)
        val chipBg = WidgetAppearancePrefs.withOpacity(HubChip, (opacity + 15).coerceAtMost(100))

        val data = loadHubWidgetData(context)
        val bibleIntent = dailyBibleIntent(context, data.bible)

        val openCalendarIntent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val quickAddCalendarIntent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(FsCalendarActivity.EXTRA_QUICK_ADD, true)
        }
        val openBudgetIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_BUDGET, true)
        }
        val addBudgetIntent = Intent(context, WidgetQuickAddBudgetActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        }
        val addNoteIntent = Intent(context, WidgetQuickAddNotebookActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        }

        provideContent {
            val prefs = currentState<Preferences>()
            val rawIdx = prefs[KEY_ACTIVE_INDEX] ?: 0
            val activeIdx = ((rawIdx % order.size) + order.size) % order.size
            val activeKey = order[activeIdx]

            Box(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(borderBg))
                    .cornerRadius(18.dp)
                    .padding(1.dp)
            ) {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .background(ColorProvider(surfaceBg))
                        .cornerRadius(17.dp)
                        .padding(10.dp)
                ) {
                    val navigationHeight = 28.dp
                    val footerHeight = 40.dp
                    val bodyHeight = LocalSize.current.height - 22.dp - navigationHeight - footerHeight - 10.dp
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().height(navigationHeight),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = GlanceModifier
                                .background(chipBg)
                                .cornerRadius(8.dp)
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                                .clickable(
                                    actionRunCallback<FsHubSwitchAction>(
                                        actionParametersOf(PARAM_DELTA to -1)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "‹",
                                style = TextStyle(
                                    color = ColorProvider(HubText),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }

                        Spacer(GlanceModifier.width(4.dp))

                        Row(
                            modifier = GlanceModifier.defaultWeight(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            order.forEachIndexed { idx, key ->
                                val isSelected = idx == activeIdx
                                val label = hubPageLabel(key, LocalSize.current.width < 300.dp)
                                Box(
                                    modifier = GlanceModifier
                                        .defaultWeight()
                                        .padding(horizontal = 2.dp)
                                        .background(if (isSelected) HubOrange else chipBg)
                                        .cornerRadius(8.dp)
                                        .padding(vertical = 4.dp)
                                        .clickable(
                                            actionRunCallback<FsHubSwitchAction>(
                                                actionParametersOf(PARAM_TARGET_INDEX to idx)
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = TextStyle(
                                            color = ColorProvider(if (isSelected) Color.Black else HubMuted),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        Spacer(GlanceModifier.width(4.dp))

                        Box(
                            modifier = GlanceModifier
                                .background(chipBg)
                                .cornerRadius(8.dp)
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                                .clickable(
                                    actionRunCallback<FsHubSwitchAction>(
                                        actionParametersOf(PARAM_DELTA to 1)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "›",
                                style = TextStyle(
                                    color = ColorProvider(HubText),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }
                        Spacer(GlanceModifier.width(4.dp))
                        Text(
                            text = "Swipe",
                            style = TextStyle(color = ColorProvider(HubOrange), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                            modifier = GlanceModifier.padding(horizontal = 3.dp, vertical = 5.dp)
                                .clickable(actionStartActivity(
                                    Intent(context, FsHubPagerActivity::class.java)
                                        .putExtra(FsHubPagerActivity.EXTRA_PAGE, activeKey)
                                ))
                        )
                    }

                    Spacer(GlanceModifier.height(6.dp))

                    Box(GlanceModifier.fillMaxWidth().defaultWeight()) {
                        // Active widget page body
                        when (activeKey) {
                            WidgetAppearancePrefs.WIDGET_CALENDAR -> {
                                val calMonthOffset = prefs[KEY_CAL_MONTH_OFFSET] ?: 0
                                val hubSize = LocalSize.current
                                FsSpanningCalendarWidgetBody(
                                    data = data.calendar,
                                    monthOffset = calMonthOffset,
                                    contentSize = DpSize(
                                        hubSize.width - 22.dp,
                                        bodyHeight
                                    ),
                                    onPrevMonth = actionRunCallback<FsHubCalMonthAction>(
                                        actionParametersOf(PARAM_CAL_DELTA to -1)
                                    ),
                                    onNextMonth = actionRunCallback<FsHubCalMonthAction>(
                                        actionParametersOf(PARAM_CAL_DELTA to 1)
                                    ),
                                    onResetToday = actionRunCallback<FsHubCalMonthAction>(
                                        actionParametersOf(PARAM_CAL_DELTA to 0)
                                    ),
                                    openCalendarIntent = openCalendarIntent,
                                    quickAddIntent = quickAddCalendarIntent,
                                    compactHeader = true
                                )
                            }
                            WidgetAppearancePrefs.WIDGET_BUDGET -> {
                                HubBudgetPage(
                                    currency = data.currency,
                                    spent = data.spent,
                                    left = (data.limit - data.spent).coerceAtLeast(0.0),
                                    progress = if (data.limit > 0) (data.spent / data.limit).toFloat().coerceIn(0f, 1f) else 0f,
                                    isHidden = data.budgetHidden,
                                    chipBg = chipBg,
                                    openIntent = openBudgetIntent,
                                    addIntent = addBudgetIntent
                                )
                            }
                            WidgetAppearancePrefs.WIDGET_BIBLE -> {
                                BibleVerseWidgetBody(data.bible, bibleIntent, bodyHeight)
                            }
                            WidgetAppearancePrefs.WIDGET_NOTEBOOK -> {
                                HubNotebookPage(
                                    entries = data.notes,
                                    chipBg = chipBg,
                                    addIntent = addNoteIntent
                                )
                            }
                        }
                    }

                    Spacer(GlanceModifier.height(4.dp))
                    Row(GlanceModifier.fillMaxWidth().height(footerHeight)) {
                        HubDoubleTapZone("‹ Previous", -1, chipBg, GlanceModifier.defaultWeight())
                        Spacer(GlanceModifier.width(4.dp))
                        HubDoubleTapZone("Next ›", 1, chipBg, GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }

    @Composable
    private fun HubDoubleTapZone(label: String, delta: Int, background: Color, modifier: GlanceModifier) {
        Box(
            modifier.fillMaxHeight().background(background).cornerRadius(9.dp)
                .clickable(
                    actionRunCallback<FsHubSwitchAction>(
                        actionParametersOf(PARAM_DELTA to delta, PARAM_DOUBLE_TAP to true)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(label, style = TextStyle(color = ColorProvider(HubText), fontSize = 11.sp), maxLines = 1)
        }
    }

    @Composable
    private fun HubBudgetPage(
        currency: String,
        spent: Double,
        left: Double,
        progress: Float,
        isHidden: Boolean,
        chipBg: Color,
        openIntent: Intent,
        addIntent: Intent
    ) {
        val spentText = if (isHidden) "$currency XXXXX.XX" else String.format(Locale.US, "%s %,.2f", currency, spent)
        val leftText = if (isHidden) "$currency XXXXX.XX" else String.format(Locale.US, "%s %,.2f", currency, left)
        val pctInt = (progress * 100f).toInt()

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .clickable(actionStartActivity(openIntent))
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "FS BUDGETING",
                    style = TextStyle(color = ColorProvider(HubOrange), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight()
                )
                Text(
                    text = "+ Add",
                    style = TextStyle(color = ColorProvider(Color.Black), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier
                        .background(HubOrange)
                        .cornerRadius(7.dp)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .clickable(actionStartActivity(addIntent))
                )
            }
            Spacer(GlanceModifier.height(10.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text("SPENT", style = TextStyle(color = ColorProvider(HubMuted), fontSize = 9.sp, fontWeight = FontWeight.Bold))
                    Text(spentText, style = TextStyle(color = ColorProvider(HubText), fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                }
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text("REMAINING", style = TextStyle(color = ColorProvider(HubMuted), fontSize = 9.sp, fontWeight = FontWeight.Bold))
                    Text(leftText, style = TextStyle(color = ColorProvider(Color(0xFF22C55E)), fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                }
            }
            Spacer(GlanceModifier.height(10.dp))
            LinearProgressIndicator(
                progress = if (isHidden) 0f else progress,
                modifier = GlanceModifier.fillMaxWidth().height(8.dp),
                color = ColorProvider(HubOrange),
                backgroundColor = ColorProvider(chipBg)
            )
            Spacer(GlanceModifier.height(6.dp))
            Text(
                text = if (isHidden) "Balance hidden • Tap to open" else "$pctInt% of monthly budget used",
                style = TextStyle(color = ColorProvider(HubMuted), fontSize = 10.sp)
            )
        }
    }

    @Composable
    private fun HubNotebookPage(
        entries: List<NotebookEntryEntity>,
        chipBg: Color,
        addIntent: Intent
    ) {
        val fmt = SimpleDateFormat("MMM d · HH:mm", Locale.US)
        Column(modifier = GlanceModifier.fillMaxSize()) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "FS NOTEBOOK",
                    style = TextStyle(color = ColorProvider(HubOrange), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight()
                )
                Text(
                    text = "+ Note",
                    style = TextStyle(color = ColorProvider(Color.Black), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier
                        .background(HubOrange)
                        .cornerRadius(7.dp)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .clickable(actionStartActivity(addIntent))
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            if (entries.isEmpty()) {
                Text(
                    text = "No pinned notes or reminders yet.",
                    style = TextStyle(color = ColorProvider(HubMuted), fontSize = 11.sp)
                )
            } else {
                entries.take(3).forEach { entry ->
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .background(chipBg)
                            .cornerRadius(8.dp)
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = entry.title,
                            style = TextStyle(color = ColorProvider(HubText), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight()
                        )
                        entry.triggerAtMillis?.let {
                            Spacer(GlanceModifier.width(6.dp))
                            Text(
                                text = fmt.format(Date(it)),
                                style = TextStyle(color = ColorProvider(if (entry.syncToCalendar) HubCyan else HubOrange), fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

class FsHubSwitchAction : ActionCallback {
    private companion object {
        val pendingSide = intPreferencesKey("hub_pending_tap_side")
        val pendingTime = longPreferencesKey("hub_pending_tap_time")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val now = SystemClock.elapsedRealtime()
        val count = WidgetAppearancePrefs.getHubOrder(context).size.coerceAtLeast(1)
        val target = parameters[FsHubWidget.PARAM_TARGET_INDEX]
        val delta = parameters[FsHubWidget.PARAM_DELTA] ?: 0
        val doubleTap = parameters[FsHubWidget.PARAM_DOUBLE_TAP] == true
        var changed = false
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                val previousTime = this[pendingTime]
                val complete = previousTime != null &&
                    HubTapPair.matches(this[pendingSide] ?: 0, previousTime, delta, now)
                if (doubleTap && !complete) {
                    this[pendingSide] = delta
                    this[pendingTime] = now
                } else {
                    remove(pendingSide)
                    remove(pendingTime)
                    val current = this[FsHubWidget.KEY_ACTIVE_INDEX] ?: 0
                    this[FsHubWidget.KEY_ACTIVE_INDEX] = Math.floorMod(target ?: (current + delta), count)
                    changed = true
                }
            }
        }
        if (changed) FsHubWidget().update(context, glanceId)
    }
}

class FsHubCalMonthAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val delta = parameters[FsHubWidget.PARAM_CAL_DELTA] ?: 0
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                if (delta == 0) {
                    this[FsHubWidget.KEY_CAL_MONTH_OFFSET] = 0
                } else {
                    val cur = this[FsHubWidget.KEY_CAL_MONTH_OFFSET] ?: 0
                    this[FsHubWidget.KEY_CAL_MONTH_OFFSET] = (cur + delta).coerceIn(-60, 60)
                }
            }
        }
        FsHubWidget().update(context, glanceId)
    }
}
