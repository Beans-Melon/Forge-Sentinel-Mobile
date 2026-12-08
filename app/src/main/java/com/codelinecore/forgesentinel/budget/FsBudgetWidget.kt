package com.codelinecore.forgesentinel.budget

import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.codelinecore.forgesentinel.MainActivity
import com.codelinecore.forgesentinel.R
import java.util.Locale

private val WidgetBg = Color(0xFF11151C)
private val WidgetChipBg = Color(0xFF1A202B)
private val WidgetText = Color(0xFFF5F7FA)
private val WidgetMuted = Color(0xFF8C95A6)
private val WidgetTrack = Color(0xFF283140)

class FsBudgetWidget : GlanceAppWidget() {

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
        val isHidden = prefs.isWidgetBalanceHidden()
        val spentText = if (isHidden) "$currency XXXXX.XX" else String.format(Locale.US, "%s %,.2f", currency, spent)
        val leftText = if (isHidden) "$currency XXXXX.XX" else String.format(Locale.US, "%s %,.2f", currency, left)
        val pctText = if (isHidden) "••%" else "$pctInt%"
        val barProgress = if (isHidden) 0f else progress

        val openBudgetIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_BUDGET, true)
        }
        val addTxIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_BUDGET_ADD, true)
        }

        provideContent {
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(WidgetBg)
                    .cornerRadius(18.dp)
                    .padding(14.dp)
                    .clickable(actionStartActivity(openBudgetIntent))
            ) {
                // Header: Shield + FORGE SENTINEL | Budgeting + This month pill
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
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
                        text = "  |  Budgeting",
                        style = TextStyle(
                            color = ColorProvider(WidgetMuted),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        modifier = GlanceModifier.defaultWeight()
                    )
                    Text(
                        text = if (isHidden) "🔒 Reveal" else "🔓 Hide",
                        style = TextStyle(color = ColorProvider(WidgetText), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        modifier = GlanceModifier
                            .background(WidgetChipBg)
                            .cornerRadius(8.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .clickable(actionRunCallback<ToggleBudgetBalanceAction>())
                    )
                }

                Spacer(GlanceModifier.height(12.dp))

                // Spent vs Left row
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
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
        BudgetPreferences(context).toggleWidgetBalanceHidden()
        FsBudgetWidget().updateAll(context)
    }
}
