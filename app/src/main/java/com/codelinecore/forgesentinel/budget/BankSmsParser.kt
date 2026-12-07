package com.codelinecore.forgesentinel.budget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import java.util.Locale
import java.util.regex.Pattern

object BankSmsParser {
    private val CUR_BEFORE_AMOUNT = Pattern.compile(
        "(QAR|QR|USD|PHP|AED|SAR|EUR|GBP|INR|KWD|BHD|OMR|\\$|€|£)\\s*[:.]?\\s*(\\d{1,3}(?:,\\d{3})*(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)",
        Pattern.CASE_INSENSITIVE
    )
    private val AMOUNT_BEFORE_CUR = Pattern.compile(
        "(\\d{1,3}(?:,\\d{3})*(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)\\s*(QAR|QR|USD|PHP|AED|SAR|EUR|GBP|INR|KWD|BHD|OMR)",
        Pattern.CASE_INSENSITIVE
    )
    private val MERCHANT_AT = Pattern.compile(
        "\\b(?:at|to|from)\\s+([A-Za-z0-9][A-Za-z0-9 &.'-]{2,28})",
        Pattern.CASE_INSENSITIVE
    )

    fun hasReadSmsPermission(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
    }

    private fun normalizeCurrency(raw: String?, fallback: String): String {
        return when (raw?.uppercase(Locale.US)) {
            "QR", "QAR" -> "QAR"
            "$", "USD" -> "USD"
            "€", "EUR" -> "EUR"
            "£", "GBP" -> "GBP"
            null, "" -> fallback
            else -> raw.uppercase(Locale.US)
        }
    }

    fun parseSms(
        sender: String,
        body: String,
        defaultCurrency: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): BudgetTransactionEntity? {
        if (body.isBlank()) return null
        val lower = body.lowercase(Locale.US)
        // Skip OTP / verification codes that have no financial keywords
        if ((lower.contains("otp") || lower.contains("verification code") || lower.contains("one-time"))
            && !lower.contains("debited") && !lower.contains("credited") && !lower.contains("purchase") && !lower.contains("spent")
        ) {
            return null
        }

        var currency = defaultCurrency
        var amount: Double? = null

        val m1 = CUR_BEFORE_AMOUNT.matcher(body)
        if (m1.find()) {
            currency = normalizeCurrency(m1.group(1), defaultCurrency)
            amount = m1.group(2)?.replace(",", "")?.toDoubleOrNull()
        } else {
            val m2 = AMOUNT_BEFORE_CUR.matcher(body)
            if (m2.find()) {
                amount = m2.group(1)?.replace(",", "")?.toDoubleOrNull()
                currency = normalizeCurrency(m2.group(2), defaultCurrency)
            }
        }
        val safeAmount = amount ?: return null
        if (safeAmount <= 0.0) return null

        val isIncome = lower.contains("credited") ||
            lower.contains("salary") ||
            lower.contains("deposit") ||
            lower.contains("received") ||
            lower.contains("refund") ||
            lower.contains("cashback")

        val category = when {
            lower.contains("salary") || lower.contains("payroll") -> "Salary"
            lower.contains("lulu") || lower.contains("carrefour") || lower.contains("al meera") ||
                lower.contains("monoprix") || lower.contains("grocer") || lower.contains("mart") || lower.contains("supermarket") -> "Groceries"
            lower.contains("woqod") || lower.contains("fuel") || lower.contains("petrol") || lower.contains("shell") || lower.contains("gas") -> "Fuel"
            lower.contains("restaurant") || lower.contains("cafe") || lower.contains("coffee") ||
                lower.contains("talabat") || lower.contains("snoonu") || lower.contains("food") -> "Dining"
            lower.contains("ooredoo") || lower.contains("vodafone") || lower.contains("kahramaa") ||
                lower.contains("bill") || lower.contains("utility") -> "Bills"
            lower.contains("transfer") || lower.contains("fawran") -> "Transfer"
            else -> "Card"
        }

        val merchant = MERCHANT_AT.matcher(body).let { m ->
            if (m.find()) m.group(1)?.trim()?.trimEnd('.', ',', ';') else null
        }

        val title = when {
            category == "Salary" -> "Salary"
            !merchant.isNullOrBlank() -> merchant
            category == "Groceries" -> "Groceries"
            category == "Fuel" -> "Fuel"
            category == "Dining" -> "Dining"
            category == "Bills" -> "Bill payment"
            category == "Transfer" -> if (isIncome) "Incoming transfer" else "Outgoing transfer"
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
                // Do NOT put LIMIT in sortOrder (throws IllegalArgumentException on Android 11+)
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC"
                )?.use { c ->
                    var scanned = 0
                    while (c.moveToNext() && scanned < 300) {
                        scanned++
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
            out.addAll(listOf("QNB", "CBQ", "QIB", "DUKHAN", "DOHABANK", "MYBANK"))
        }
        return out.toList()
    }

    fun previewLatestFromSender(
        context: Context,
        sender: String,
        defaultCurrency: String
    ): Pair<BudgetTransactionEntity, Boolean> {
        val target = sender.trim().uppercase(Locale.US)
        if (hasReadSmsPermission(context) && target.isNotEmpty()) {
            try {
                context.contentResolver.query(
                    Telephony.Sms.Inbox.CONTENT_URI,
                    arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC"
                )?.use { c ->
                    var scanned = 0
                    while (c.moveToNext() && scanned < 300) {
                        scanned++
                        val addr = c.getString(0)?.trim()?.uppercase(Locale.US).orEmpty()
                        if (addr.contains(target) || target.contains(addr)) {
                            val parsed = parseSms(addr, c.getString(1).orEmpty(), defaultCurrency, c.getLong(2))
                            if (parsed != null) return parsed to true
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
        ) to false
    }

    suspend fun importRecentFromSenders(
        context: Context,
        senders: Set<String>,
        defaultCurrency: String,
        lookbackDays: Int = 60
    ): Int {
        if (!hasReadSmsPermission(context) || senders.isEmpty()) return 0
        val cutoffMs = System.currentTimeMillis() - (lookbackDays.toLong() * 86_400_000L)
        val dao = BudgetDatabase.getInstance(context).transactionDao()
        val normalizedTargets = senders.map { it.trim().uppercase(Locale.US) }.filter { it.isNotEmpty() }
        var imported = 0
        try {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(cutoffMs.toString()),
                "${Telephony.Sms.DATE} DESC"
            )?.use { c ->
                var scanned = 0
                while (c.moveToNext() && scanned < 500) {
                    scanned++
                    val addr = c.getString(0)?.trim()?.uppercase(Locale.US).orEmpty()
                    if (addr.isEmpty()) continue
                    if (normalizedTargets.any { t -> addr.contains(t) || t.contains(addr) }) {
                        val ts = c.getLong(2)
                        val parsed = parseSms(addr, c.getString(1).orEmpty(), defaultCurrency, ts)
                        if (parsed != null) {
                            dao.upsert(parsed.copy(id = "sms_${addr}_${ts}"))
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
