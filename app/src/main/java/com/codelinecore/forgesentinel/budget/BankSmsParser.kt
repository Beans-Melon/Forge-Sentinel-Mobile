package com.codelinecore.forgesentinel.budget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import java.util.Locale
import java.util.regex.Pattern

object BankSmsParser {
    private val AMOUNT_BEFORE_CUR = Pattern.compile(
        "(\\d{1,3}(?:,\\d{3})*(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)\\s*(QAR|USD|PHP|AED|SAR|EUR|GBP|INR|KWD|BHD|OMR)",
        Pattern.CASE_INSENSITIVE
    )
    private val CUR_BEFORE_AMOUNT = Pattern.compile(
        "(QAR|USD|PHP|AED|SAR|EUR|GBP|INR|KWD|BHD|OMR)\\s*[:.]?\\s*(\\d{1,3}(?:,\\d{3})*(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)",
        Pattern.CASE_INSENSITIVE
    )

    fun hasReadSmsPermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    }

    fun parseSms(
        sender: String,
        body: String,
        defaultCurrency: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): BudgetTransactionEntity? {
        if (body.isBlank()) return null
        var currency = defaultCurrency
        var amount: Double? = null

        val m1 = CUR_BEFORE_AMOUNT.matcher(body)
        if (m1.find()) {
            currency = m1.group(1)?.uppercase(Locale.US) ?: defaultCurrency
            amount = m1.group(2)?.replace(",", "")?.toDoubleOrNull()
        } else {
            val m2 = AMOUNT_BEFORE_CUR.matcher(body)
            if (m2.find()) {
                amount = m2.group(1)?.replace(",", "")?.toDoubleOrNull()
                currency = m2.group(2)?.uppercase(Locale.US) ?: defaultCurrency
            }
        }
        val safeAmount = amount ?: return null
        if (safeAmount <= 0.0) return null

        val lower = body.lowercase(Locale.US)
        val isIncome = lower.contains("credited") ||
            lower.contains("salary") ||
            lower.contains("deposit") ||
            lower.contains("received") ||
            lower.contains("refund")

        val category = when {
            lower.contains("salary") || lower.contains("payroll") -> "Salary"
            lower.contains("lulu") || lower.contains("carrefour") || lower.contains("grocer") || lower.contains("mart") || lower.contains("supermarket") -> "Groceries"
            lower.contains("woqod") || lower.contains("fuel") || lower.contains("petrol") || lower.contains("shell") || lower.contains("gas") -> "Fuel"
            lower.contains("restaurant") || lower.contains("cafe") || lower.contains("coffee") || lower.contains("talabat") || lower.contains("food") -> "Dining"
            lower.contains("ooredoo") || lower.contains("vodafone") || lower.contains("kahramaa") || lower.contains("bill") || lower.contains("utility") -> "Bills"
            lower.contains("transfer") -> "Transfer"
            else -> "Card"
        }

        val title = when (category) {
            "Salary" -> "Salary"
            "Groceries" -> "Groceries"
            "Fuel" -> "Fuel"
            "Dining" -> "Dining"
            "Bills" -> "Bill payment"
            "Transfer" -> if (isIncome) "Incoming transfer" else "Outgoing transfer"
            else -> if (isIncome) "Account credit" else "Card purchase"
        }

        return BudgetTransactionEntity(
            title = title,
            category = category,
            amount = safeAmount,
            isIncome = isIncome,
            currency = currency,
            source = "Bank SMS",
            sender = sender.trim().uppercase(Locale.US),
            timestampMillis = timestampMillis
        )
    }

    fun listCandidateSenders(context: Context): List<String> {
        val out = LinkedHashSet<String>()
        if (hasReadSmsPermission(context)) {
            try {
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC LIMIT 120"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val addr = c.getString(0)?.trim()?.uppercase(Locale.US).orEmpty()
                        val body = c.getString(1).orEmpty()
                        if (addr.isNotEmpty() && parseSms(addr, body, "QAR") != null) {
                            out.add(addr)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        if (out.isEmpty()) {
            out.addAll(listOf("MYBANK", "QNB", "CBQ", "QIB", "DUKHAN", "DOHABANK"))
        }
        return out.toList()
    }

    fun previewLatestFromSender(
        context: Context,
        sender: String,
        defaultCurrency: String
    ): BudgetTransactionEntity {
        val target = sender.trim().uppercase(Locale.US)
        if (hasReadSmsPermission(context) && target.isNotEmpty()) {
            try {
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC LIMIT 120"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val addr = c.getString(0)?.trim()?.uppercase(Locale.US).orEmpty()
                        if (addr.contains(target) || target.contains(addr)) {
                            val parsed = parseSms(addr, c.getString(1).orEmpty(), defaultCurrency, c.getLong(2))
                            if (parsed != null) return parsed
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return BudgetTransactionEntity(
            title = "Card purchase",
            category = "Card",
            amount = 185.50,
            isIncome = false,
            currency = defaultCurrency,
            source = "Bank SMS",
            sender = target.ifEmpty { "MYBANK" }
        )
    }

    suspend fun importThisMonthFromSender(
        context: Context,
        sender: String,
        defaultCurrency: String
    ): Int {
        if (!hasReadSmsPermission(context)) return 0
        val target = sender.trim().uppercase(Locale.US)
        if (target.isEmpty()) return 0
        val (startMs, endMs) = BudgetPreferences.currentMonthRange()
        val dao = BudgetDatabase.getInstance(context).transactionDao()
        var imported = 0
        try {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} < ?",
                arrayOf(startMs.toString(), endMs.toString()),
                "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val addr = c.getString(0)?.trim()?.uppercase(Locale.US).orEmpty()
                    if (addr.contains(target) || target.contains(addr)) {
                        val parsed = parseSms(addr, c.getString(1).orEmpty(), defaultCurrency, c.getLong(2))
                        if (parsed != null) {
                            dao.upsert(parsed.copy(id = "sms_${addr}_${c.getLong(2)}"))
                            imported++
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return imported
    }
}
