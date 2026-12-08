package com.codelinecore.forgesentinel.budget

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * Bridges Metals Calc -> InstallmentCalculatorActivity -> FS Budgeting.
 * Registers monthly installment entries (and optional down payment) directly into Room
 * starting on the user-selected Day/Month/Year, and refreshes the FS Budgeting Glance widget.
 */
object InstallmentBudgetBridge {

    @JvmStatic
    fun registerInstallmentPlan(
        context: Context,
        planTitle: String,
        monthlyEmi: Double,
        downPayment: Double,
        adminFee: Double,
        termMonths: Int,
        currency: String,
        startYear: Int,
        startMonthZeroBased: Int,
        startDayOfMonth: Int,
        includeDownPayment: Boolean,
        registerAllMonths: Boolean,
        onComplete: java.util.function.IntConsumer?
    ) {
        val appCtx = context.applicationContext
        val safeTitle = planTitle.trim().ifBlank { "Installment Plan" }
        val safeTerm = termMonths.coerceIn(1, 360)
        val monthsToInsert = if (registerAllMonths) safeTerm else 1

        CoroutineScope(Dispatchers.IO).launch {
            val dao = BudgetDatabase.getInstance(appCtx).transactionDao()
            var inserted = 0

            val startCal = makeClampedDate(startYear, startMonthZeroBased, startDayOfMonth, 9, 0)

            val upfront = downPayment + adminFee
            if (includeDownPayment && upfront > 0.0) {
                dao.upsert(
                    BudgetTransactionEntity(
                        title = "$safeTitle (Down Payment)",
                        category = "Bills",
                        amount = round2(upfront),
                        isIncome = false,
                        currency = currency.ifBlank { "QAR" },
                        source = "Installments",
                        sender = "FS Installments",
                        timestampMillis = startCal.timeInMillis
                    )
                )
                inserted++
            }

            if (monthlyEmi > 0.0) {
                for (m in 1..monthsToInsert) {
                    val dueCal = makeClampedDate(
                        startYear,
                        startMonthZeroBased + (m - 1),
                        startDayOfMonth,
                        10,
                        0
                    )
                    val label = if (safeTerm > 1) "$safeTitle ($m/$safeTerm)" else safeTitle
                    dao.upsert(
                        BudgetTransactionEntity(
                            title = label,
                            category = "Bills",
                            amount = round2(monthlyEmi),
                            isIncome = false,
                            currency = currency.ifBlank { "QAR" },
                            source = "Installments",
                            sender = "FS Installments",
                            timestampMillis = dueCal.timeInMillis
                        )
                    )
                    inserted++
                }
            }

            runCatching { FsBudgetWidget().updateAll(appCtx) }

            val finalCount = inserted
            if (onComplete != null) {
                Handler(Looper.getMainLooper()).post { onComplete.accept(finalCount) }
            }
        }
    }

    private fun makeClampedDate(year: Int, monthZeroBased: Int, dayOfMonth: Int, hour: Int, minute: Int): Calendar {
        val cal = Calendar.getInstance()
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.YEAR, year)
        cal.set(Calendar.MONTH, monthZeroBased)
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        cal.set(Calendar.DAY_OF_MONTH, dayOfMonth.coerceIn(1, maxDay))
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal
    }

    private fun round2(v: Double): Double = String.format(Locale.US, "%.2f", v).toDouble()
}
