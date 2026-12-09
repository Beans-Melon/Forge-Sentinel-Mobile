package com.codelinecore.forgesentinel.budget

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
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
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.codelinecore.forgesentinel.MainActivity
import com.codelinecore.forgesentinel.R
import com.codelinecore.forgesentinel.WidgetAppearancePrefs
import java.util.Locale

private val WidgetBg = Color(0xFF14181F)     // Carbon Slate
private val WidgetChipBg = Color(0xFF1E242E) // Graphite Steel
private val WidgetText = Color(0xFFF5F7FA)   // Titanium White
private val WidgetMuted = Color(0xFF94A3B8)  // Brushed Silver
private val WidgetTrack = Color(0xFF2A313D)  // Hairline Alloy

class FsBudgetWidget : GlanceAppWidget() {

    companion object {
        val KEY_BALANCE_HIDDEN = booleanPreferencesKey("budget_balance_hidden")
    }

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val prefs = BudgetPreferences(context)
        val currency = prefs.getCurrency()
        val limit = prefs.getMonthlyLimit()
        val (startMs, endMs) = BudgetPreferences.currentMonthRange()
        val txs = BudgetDatabase.getInstance(context).transactionDao().getForRange(startMs, endMs)
        val spent = txs.filter { !it.isIncome }.sumOf { it.amount }
        val left = (limit - spent).coerceAtLeast(0.0)
        val progress = if (limit > 0) (spent / limit).toFloat().coerceIn(0f, 1f) else 0f
        val pctInt = (progress * 100f).toInt()
        val fallbackHidden = prefs.isWidgetBalanceHidden()
        val bgOpacity = WidgetAppearancePrefs.getBudgetOpacity(context)
        val surfaceBg = WidgetAppearancePrefs.withOpacity(WidgetBg, bgOpacity)
        val chipBg = WidgetAppearancePrefs.withOpacity(WidgetChipBg, (bgOpacity + 15).coerceAtMost(100))

        val openBudgetIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_BUDGET, true)
        }
        val addTxIntent = Intent(context, WidgetQuickAddBudgetActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        }

        provideContent {
            val glancePrefs = currentState<Preferences>()
            val isHidden = glancePrefs[KEY_BALANCE_HIDDEN] ?: fallbackHidden
            val spentText = if (isHidden) "$currency XXXXX.XX" else String.format(Locale.US, "%s %,.2f", currency, spent)
            val leftText = if (isHidden) "$currency XXXXX.XX" else String.format(Locale.US, "%s %,.2f", currency, left)
            val pctText = if (isHidden) "••%" else "$pctInt%"
            val barProgress = if (isHidden) 0f else progress

            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(surfaceBg)
                    .cornerRadius(18.dp)
                    .padding(14.dp)
            ) {
                // Header: Shield + FORGE SENTINEL | Budgeting + dedicated Reveal/Hide button
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .clickable(actionStartActivity(openBudgetIntent)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.fs_icon),
                            contentDescription = "Forge Sentinel",
                            modifier = GlanceModifier.size(20.dp)
                        )
                        Spacer(GlanceModifier.width(6.dp))
                        Text(
                            text = "FORGE SENTINEL",
                            style = TextStyle(
                                color = ColorProvider(WidgetText),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Text(
                            text = " | Budget",
                            style = TextStyle(
                                color = ColorProvider(WidgetMuted),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    }
                    Box(
                        modifier = GlanceModifier
                            .background(chipBg)
                            .cornerRadius(10.dp)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .clickable(actionRunCallback<ToggleBudgetBalanceAction>()),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isHidden) "🔒 Reveal" else "🔓 Hide",
                            style = TextStyle(
                                color = ColorProvider(WidgetText),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }

                Spacer(GlanceModifier.height(10.dp))

                // Spent vs Left row (tapping opens Budgeting)
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity(openBudgetIntent)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text(
                            text = spentText,
                            style = TextStyle(
                                color = ColorProvider(WidgetText),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Text(
                            text = "spent",
                            style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 11.sp)
                        )
                    }
                    Column(modifier = GlanceModifier.defaultWeight()) {
                        Text(
                            text = leftText,
                            style = TextStyle(
                                color = ColorProvider(WidgetText),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        Text(
                            text = "left",
                            style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 11.sp)
                        )
                    }
                }

                Spacer(GlanceModifier.height(10.dp))

                // White progress bar + percentage
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LinearProgressIndicator(
                        progress = barProgress,
                        color = ColorProvider(Color.White),
                        backgroundColor = ColorProvider(WidgetTrack),
                        modifier = GlanceModifier.defaultWeight().height(8.dp)
                    )
                    Spacer(GlanceModifier.width(8.dp))
                    Text(
                        text = pctText,
                        style = TextStyle(color = ColorProvider(WidgetMuted), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    )
                }

                Spacer(GlanceModifier.height(12.dp))

                // Full-width crisp white + Add button
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(Color.White)
                        .cornerRadius(10.dp)
                        .padding(vertical = 9.dp)
                        .clickable(actionStartActivity(addTxIntent)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "+ Add",
                        style = TextStyle(
                            color = ColorProvider(Color.Black),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }
}

class ToggleBudgetBalanceAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val prefs = BudgetPreferences(context)
        var nextHidden = !prefs.isWidgetBalanceHidden()
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { state ->
            val current = state[FsBudgetWidget.KEY_BALANCE_HIDDEN] ?: prefs.isWidgetBalanceHidden()
            nextHidden = !current
            state.toMutablePreferences().apply {
                this[FsBudgetWidget.KEY_BALANCE_HIDDEN] = nextHidden
            }
        }
        prefs.setWidgetBalanceHidden(nextHidden)
        FsBudgetWidget().update(context, glanceId)
    }
}
