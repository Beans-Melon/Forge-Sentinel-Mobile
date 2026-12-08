package com.codelinecore.forgesentinel.budget

import android.content.Context
import java.util.Calendar
import java.util.Locale

class BudgetPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("fs_budget_prefs", Context.MODE_PRIVATE)

    fun getMonthlyLimit(): Double {
        return Double.fromBits(prefs.getLong("monthly_limit", 6000.0.toBits())).coerceAtLeast(100.0)
    }

    fun setMonthlyLimit(limit: Double) {
        prefs.edit().putLong("monthly_limit", limit.coerceAtLeast(100.0).toBits()).apply()
    }

    fun getCurrency(): String {
        return prefs.getString("currency", "QAR") ?: "QAR"
    }

    fun setCurrency(code: String) {
        prefs.edit().putString("currency", code.trim().uppercase(Locale.US).ifBlank { "QAR" }).apply()
    }

    fun getLinkedSenders(): Set<String> {
        return prefs.getStringSet("linked_senders", emptySet())?.toSet() ?: emptySet()
    }

    fun addLinkedSender(sender: String) {
        val clean = sender.trim().uppercase(Locale.US)
        if (clean.isEmpty()) return
        val next = getLinkedSenders().toMutableSet()
        next.add(clean)
        prefs.edit().putStringSet("linked_senders", next).apply()
    }

    fun removeLinkedSender(sender: String) {
        val next = getLinkedSenders().toMutableSet()
        next.remove(sender.trim().uppercase(Locale.US))
        prefs.edit().putStringSet("linked_senders", next).apply()
    }

    fun isWidgetBalanceHidden(): Boolean {
        return prefs.getBoolean("widget_balance_hidden", true)
    }

    fun setWidgetBalanceHidden(hidden: Boolean) {
        prefs.edit().putBoolean("widget_balance_hidden", hidden).apply()
    }

    fun toggleWidgetBalanceHidden(): Boolean {
        val next = !isWidgetBalanceHidden()
        setWidgetBalanceHidden(next)
        return next
    }

    companion object {
        fun currentMonthRange(): Pair<Long, Long> {
            val start = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val end = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
            return start.timeInMillis to end.timeInMillis
        }

        fun lastMonthRange(): Pair<Long, Long> {
            val end = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val start = (end.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
            return start.timeInMillis to end.timeInMillis
        }
    }
}
