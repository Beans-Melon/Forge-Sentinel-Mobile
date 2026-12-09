package com.codelinecore.forgesentinel

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.glance.appwidget.updateAll
import com.codelinecore.forgesentinel.budget.FsBudgetWidget
import com.codelinecore.forgesentinel.fscalendar.widget.FsCalendarGlanceWidget
import com.codelinecore.forgesentinel.notebook.FsNotebookWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Shared widget background opacity (0% = fully transparent, 100% = solid Carbon Slate)
 * across all Forge Sentinel Mobile home screen widgets.
 */
object WidgetAppearancePrefs {
    private const val PREFS = "fs_widget_appearance"
    private const val KEY_BUDGET_OPACITY = "opacity_budget"
    private const val KEY_NOTEBOOK_OPACITY = "opacity_notebook"
    private const val KEY_CALENDAR_OPACITY = "opacity_calendar"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun getBudgetOpacity(context: Context): Int =
        prefs(context).getInt(KEY_BUDGET_OPACITY, 100).coerceIn(0, 100)

    @JvmStatic
    fun setBudgetOpacity(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_BUDGET_OPACITY, percent.coerceIn(0, 100)).apply()
    }

    @JvmStatic
    fun getNotebookOpacity(context: Context): Int =
        prefs(context).getInt(KEY_NOTEBOOK_OPACITY, 100).coerceIn(0, 100)

    @JvmStatic
    fun setNotebookOpacity(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_NOTEBOOK_OPACITY, percent.coerceIn(0, 100)).apply()
    }

    @JvmStatic
    fun getCalendarOpacity(context: Context): Int =
        prefs(context).getInt(KEY_CALENDAR_OPACITY, 100).coerceIn(0, 100)

    @JvmStatic
    fun setCalendarOpacity(context: Context, percent: Int) {
        prefs(context).edit().putInt(KEY_CALENDAR_OPACITY, percent.coerceIn(0, 100)).apply()
    }

    @JvmStatic
    fun setAllOpacity(context: Context, percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        prefs(context).edit()
            .putInt(KEY_BUDGET_OPACITY, clamped)
            .putInt(KEY_NOTEBOOK_OPACITY, clamped)
            .putInt(KEY_CALENDAR_OPACITY, clamped)
            .apply()
    }

    fun withOpacity(baseColor: Color, opacityPercent: Int): Color {
        val alpha = (opacityPercent.coerceIn(0, 100) / 100f)
        return baseColor.copy(alpha = alpha)
    }

    @JvmStatic
    fun refreshAllWidgets(context: Context) {
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { FsBudgetWidget().updateAll(appCtx) }
            runCatching { FsNotebookWidget().updateAll(appCtx) }
            runCatching { FsCalendarGlanceWidget().updateAll(appCtx) }
        }
    }
}
