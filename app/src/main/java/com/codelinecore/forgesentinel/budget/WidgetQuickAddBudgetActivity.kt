package com.codelinecore.forgesentinel.budget

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Lightweight translucent overlay launched directly from the FS Budgeting widget's "+ Add" button.
 * Floats over the user's home screen without opening the main Forge Sentinel application,
 * saves directly to Room, refreshes the widget, and dismisses cleanly.
 */
class WidgetQuickAddBudgetActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = BudgetPreferences(this)
        val currency = prefs.getCurrency()

        setContent {
            QuickAddBudgetOverlay(
                currency = currency,
                onDismiss = { finish() },
                onSave = { title, amount, category, isIncome ->
                    val appCtx = applicationContext
                    val finalTitle = title.trim().ifBlank { category }
                    val dao = BudgetDatabase.getInstance(appCtx).transactionDao()
                    dao.upsert(
                        BudgetTransactionEntity(
                            title = finalTitle,
                            category = category,
                            amount = amount,
                            isIncome = isIncome,
                            currency = currency,
                            source = "Widget",
                            timestampMillis = System.currentTimeMillis()
                        )
                    )
                    runCatching { FsBudgetWidget().updateAll(appCtx) }
                    withContext(Dispatchers.Main) {
                        val sign = if (isIncome) "+" else "-"
                        Toast.makeText(
                            appCtx,
                            String.format(Locale.US, "Saved %s%s %,.2f (%s)", sign, currency, amount, finalTitle),
                            Toast.LENGTH_SHORT
                        ).show()
                        finish()
                    }
                }
            )
        }
    }
}

@Composable
private fun QuickAddBudgetOverlay(
    currency: String,
    onDismiss: () -> Unit,
    onSave: suspend (title: String, amount: Double, category: String, isIncome: Boolean) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var amountStr by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var isIncome by remember { mutableStateOf(false) }
    var category by remember { mutableStateOf("Groceries") }

    val categories = if (isIncome) {
        listOf("Salary", "Transfer", "Bonus", "General")
    } else {
        listOf("Groceries", "Dining", "Fuel", "Bills", "Card", "General")
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0xFFFF6200),
        unfocusedBorderColor = Color(0xFF2A313D),
        focusedTextColor = Color(0xFFF5F7FA),
        unfocusedTextColor = Color(0xFFF5F7FA),
        focusedLabelColor = Color(0xFFFF6200),
        unfocusedLabelColor = Color(0xFF94A3B8),
        cursorColor = Color(0xFFFF6200)
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF14181F),
            border = BorderStroke(1.dp, Color(0xFF2A313D))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "QUICK ADD TRANSACTION",
                        color = Color(0xFFFF6B00),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = currency,
                        color = Color(0xFF8C95A6),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Expense / Income Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(false to "Expense (−)", true to "Income (+)").forEach { (inc, label) ->
                        val active = isIncome == inc
                        val accent = if (inc) Color(0xFF10B981) else Color(0xFFFF6B00)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) accent.copy(alpha = 0.2f) else Color(0xFF1A202B),
                            border = BorderStroke(1.dp, if (active) accent else Color(0xFF283140)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    isIncome = inc
                                    category = if (inc) "Salary" else "Groceries"
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                Text(
                                    text = label,
                                    color = if (active) accent else Color(0xFF8C95A6),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("Amount ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Description (optional, defaults to category)") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )

                // Category Quick Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        val active = cat == category
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) Color.White else Color(0xFF1A202B),
                            border = BorderStroke(1.dp, if (active) Color.White else Color(0xFF283140)),
                            modifier = Modifier.clickable { category = cat }
                        ) {
                            Text(
                                text = cat,
                                color = if (active) Color.Black else Color(0xFFF5F7FA),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = Color(0xFF8C95A6))
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val amt = amountStr.trim().replace(",", "").toDoubleOrNull() ?: 0.0
                            if (amt > 0.0) {
                                scope.launch(Dispatchers.IO) {
                                    onSave(title, amt, category, isIncome)
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White)
                    ) {
                        Text("Save", color = Color.Black, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
