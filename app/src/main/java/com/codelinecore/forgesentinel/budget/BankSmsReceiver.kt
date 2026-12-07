package com.codelinecore.forgesentinel.budget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

class BankSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null || intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val prefs = BudgetPreferences(context)
        val linked = prefs.getLinkedSenders()
        if (linked.isEmpty()) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val sender = messages[0].originatingAddress?.trim()?.uppercase(Locale.US).orEmpty()
        if (sender.isEmpty()) return
        val matched = linked.any { s -> sender.contains(s) || s.contains(sender) }
        if (!matched) return

        val body = messages.joinToString("") { it.messageBody.orEmpty() }
        val parsed = BankSmsParser.parseSms(sender, body, prefs.getCurrency()) ?: return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                BudgetDatabase.getInstance(context.applicationContext)
                    .transactionDao()
                    .upsert(parsed)
                FsBudgetWidget().updateAll(context.applicationContext)
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
