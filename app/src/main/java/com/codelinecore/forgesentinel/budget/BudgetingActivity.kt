package com.codelinecore.forgesentinel.budget

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import com.codelinecore.forgesentinel.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val BgObsidian = Color(0xFF0A0C10)
private val CardSurface = Color(0xFF13171F)
private val CardElevated = Color(0xFF1A202B)
private val CardBorder = Color(0xFF242B37)
private val TextMain = Color(0xFFF5F7FA)
private val TextSub = Color(0xFF8C95A6)
private val WarnAmber = Color(0xFFF4B400)
private val DangerRed = Color(0xFFE74C3C)

private enum class BudgetPeriod(val label: String) {
    THIS_MONTH("This month"),
    LAST_MONTH("Last month"),
    ALL_TIME("All time")
}

class BudgetingActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_ADD = "open_budget_add"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0A0C10.toInt()
        window.navigationBarColor = 0xFF0A0C10.toInt()
        val openAdd = intent?.getBooleanExtra(EXTRA_OPEN_ADD, false) == true

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color.White,
                    background = BgObsidian,
                    surface = CardSurface,
                    onPrimary = Color.Black,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                BudgetingScreen(initialOpenAdd = openAdd, onClose = { finish() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BudgetingScreen(
    initialOpenAdd: Boolean,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { BudgetDatabase.getInstance(ctx).transactionDao() }
    val prefs = remember { BudgetPreferences(ctx) }

    val allTx by dao.observeAll().collectAsState(initial = emptyList())
    var period by remember { mutableStateOf(BudgetPeriod.THIS_MONTH) }
    var periodMenuOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }

    var monthlyLimit by remember { mutableDoubleStateOf(prefs.getMonthlyLimit()) }
    var currency by remember { mutableStateOf(prefs.getCurrency()) }

    var showAddSheet by remember { mutableStateOf(initialOpenAdd) }
    var editingTx by remember { mutableStateOf<BudgetTransactionEntity?>(null) }
    var showBankSmsSheet by remember { mutableStateOf(false) }
    var showBudgetLimitDialog by remember { mutableStateOf(false) }

    val smsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    val periodTx = remember(allTx, period) {
        when (period) {
            BudgetPeriod.ALL_TIME -> allTx
            BudgetPeriod.THIS_MONTH -> {
                val (s, e) = BudgetPreferences.currentMonthRange()
                allTx.filter { it.timestampMillis in s until e }
            }
            BudgetPeriod.LAST_MONTH -> {
                val (s, e) = BudgetPreferences.lastMonthRange()
                allTx.filter { it.timestampMillis in s until e }
            }
        }
    }

    val moneyIn = remember(periodTx) { periodTx.filter { it.isIncome }.sumOf { it.amount } }
    val moneyOut = remember(periodTx) { periodTx.filter { !it.isIncome }.sumOf { it.amount } }
    val netFlow = moneyIn - moneyOut
    val spentRatio = if (monthlyLimit > 0) (moneyOut / monthlyLimit) else 0.0

    Scaffold(
        containerColor = BgObsidian,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.fs_icon),
                    contentDescription = "Forge Sentinel",
                    modifier = Modifier
                        .size(28.dp)
                        .clickable { onClose() }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "FORGE SENTINEL",
                    color = TextMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(onClick = { overflowOpen = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = TextMain)
                    }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false },
                        modifier = Modifier.background(CardSurface)
                    ) {
                        DropdownMenuItem(
                            text = { Text("Set monthly budget limit", color = TextMain) },
                            onClick = {
                                overflowOpen = false
                                showBudgetLimitDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Link bank SMS alerts", color = TextMain) },
                            onClick = {
                                overflowOpen = false
                                showBankSmsSheet = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Clear all transactions", color = DangerRed) },
                            onClick = {
                                overflowOpen = false
                                scope.launch(Dispatchers.IO) {
                                    dao.clearAll()
                                    FsBudgetWidget().updateAll(ctx)
                                }
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            // Title + Period dropdown
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Budgeting",
                        color = TextMain,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(CardSurface)
                                .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                                .clickable { periodMenuOpen = true }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(period.label, color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = TextSub, modifier = Modifier.size(16.dp))
                        }
                        DropdownMenu(
                            expanded = periodMenuOpen,
                            onDismissRequest = { periodMenuOpen = false },
                            modifier = Modifier.background(CardSurface)
                        ) {
                            BudgetPeriod.entries.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.label, color = TextMain) },
                                    onClick = { period = p; periodMenuOpen = false }
                                )
                            }
                        }
                    }
                }
            }

            // Budget limit warning banner
            if (spentRatio >= 0.75) {
                item {
                    val over = spentRatio >= 1.0
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = if (over) DangerRed else WarnAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (over) "Over monthly budget limit (${(spentRatio * 100).toInt()}%)" else "Near budget limit",
                            color = if (over) DangerRed else TextMain,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Hero Net Cash Flow Card
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(CardSurface)
                        .border(1.dp, CardBorder, RoundedCornerShape(16.dp))
                        .padding(18.dp)
                ) {
                    Text("Net cash flow", color = TextSub, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatSigned(netFlow, currency),
                        color = TextMain,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = CardBorder, thickness = 1.dp)
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Money in", color = TextSub, fontSize = 12.sp)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "+${formatAmount(moneyIn, currency)}",
                                color = TextMain,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Money out", color = TextSub, fontSize = 12.sp)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "−${formatAmount(moneyOut, currency)}",
                                color = TextMain,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Primary Action Row (+ Add transaction | Bank SMS)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            editingTx = null
                            showAddSheet = true
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color.White,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier.weight(1.25f)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add transaction", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { showBankSmsSheet = true },
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = CardSurface,
                            contentColor = TextMain
                        ),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier.weight(0.95f)
                    ) {
                        Icon(Icons.Default.AccountBalance, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bank SMS", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Recent transactions header
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Recent transactions",
                    color = TextMain,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (periodTx.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(CardSurface)
                            .border(1.dp, CardBorder, RoundedCornerShape(14.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No transactions yet. Tap + Add transaction or link Bank SMS.",
                            color = TextSub,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(periodTx, key = { it.id }) { tx ->
                    TransactionRowCard(
                        tx = tx,
                        onClick = {
                            editingTx = tx
                            showAddSheet = true
                        }
                    )
                }
            }
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = CardSurface
        ) {
            AddTransactionSheet(
                existing = editingTx,
                defaultCurrency = currency,
                onSave = { item ->
                    scope.launch(Dispatchers.IO) {
                        dao.upsert(item)
                        FsBudgetWidget().updateAll(ctx)
                        withContext(Dispatchers.Main) { showAddSheet = false }
                    }
                },
                onDelete = { item ->
                    scope.launch(Dispatchers.IO) {
                        dao.deleteById(item.id)
                        FsBudgetWidget().updateAll(ctx)
                        withContext(Dispatchers.Main) { showAddSheet = false }
                    }
                }
            )
        }
    }

    if (showBankSmsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBankSmsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = CardSurface
        ) {
            LinkBankAlertsSheet(
                defaultCurrency = currency,
                onRequestSmsPerms = {
                    smsPermLauncher.launch(
                        arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                    )
                },
                onLinkSender = { sender ->
                    prefs.addLinkedSender(sender)
                    scope.launch(Dispatchers.IO) {
                        val count = BankSmsParser.importThisMonthFromSender(ctx, sender, currency)
                        FsBudgetWidget().updateAll(ctx)
                        withContext(Dispatchers.Main) {
                            showBankSmsSheet = false
                            Toast.makeText(
                                ctx,
                                if (count > 0) "Linked $sender · Imported $count transaction(s)" else "Linked $sender for live SMS alerts",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            )
        }
    }

    if (showBudgetLimitDialog) {
        var limitText by remember { mutableStateOf(String.format(Locale.US, "%.0f", monthlyLimit)) }
        var curText by remember { mutableStateOf(currency) }
        AlertDialog(
            onDismissRequest = { showBudgetLimitDialog = false },
            containerColor = CardSurface,
            title = { Text("Budget Settings", color = TextMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = limitText,
                        onValueChange = { limitText = it },
                        label = { Text("Monthly spending limit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = curText,
                        onValueChange = { curText = it },
                        label = { Text("Currency (e.g. QAR, USD, PHP)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = limitText.toDoubleOrNull() ?: monthlyLimit
                    prefs.setMonthlyLimit(v)
                    prefs.setCurrency(curText)
                    monthlyLimit = prefs.getMonthlyLimit()
                    currency = prefs.getCurrency()
                    showBudgetLimitDialog = false
                    scope.launch(Dispatchers.IO) { FsBudgetWidget().updateAll(ctx) }
                }) { Text("Save", color = Color.White, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showBudgetLimitDialog = false }) { Text("Cancel", color = TextSub) }
            }
        )
    }
}

@Composable
private fun TransactionRowCard(tx: BudgetTransactionEntity, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardSurface)
            .border(1.dp, CardBorder, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CardElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = categoryIcon(tx.category),
                contentDescription = tx.category,
                tint = TextMain,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tx.title,
                color = TextMain,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = tx.source,
                color = TextSub,
                fontSize = 12.sp
            )
        }
        val sign = if (tx.isIncome) "+" else "−"
        Text(
            text = "$sign${formatAmount(tx.amount, tx.currency)}",
            color = TextMain,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun LinkBankAlertsSheet(
    defaultCurrency: String,
    onRequestSmsPerms: () -> Unit,
    onLinkSender: (String) -> Unit
) {
    val ctx = LocalContext.current
    val candidates = remember { BankSmsParser.listCandidateSenders(ctx) }
    var selectedSender by remember { mutableStateOf(candidates.firstOrNull() ?: "MYBANK") }
    var menuOpen by remember { mutableStateOf(false) }

    val previewTx = remember(selectedSender, defaultCurrency) {
        BankSmsParser.previewLatestFromSender(ctx, selectedSender, defaultCurrency)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Link bank alerts",
            color = TextMain,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Bank sender", color = TextSub, fontSize = 13.sp)
            Box {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(CardElevated)
                        .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                        .clickable { menuOpen = true }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedSender,
                        color = TextMain,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = TextSub)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    modifier = Modifier.background(CardElevated)
                ) {
                    candidates.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(s, color = TextMain) },
                            onClick = { selectedSender = s; menuOpen = false }
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Preview", color = TextSub, fontSize = 13.sp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(BgObsidian)
                    .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CardElevated),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon(previewTx.category),
                        contentDescription = null,
                        tint = TextMain,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = previewTx.title,
                    color = TextMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                val sign = if (previewTx.isIncome) "+" else "−"
                Text(
                    text = "$sign${formatAmount(previewTx.amount, previewTx.currency)}",
                    color = TextMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!BankSmsParser.hasReadSmsPermission(ctx)) {
            OutlinedButton(
                onClick = onRequestSmsPerms,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Grant SMS Permission to Scan Inbox", color = TextMain, fontSize = 12.sp)
            }
        }

        Button(
            onClick = { onLinkSender(selectedSender) },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Link sender", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddTransactionSheet(
    existing: BudgetTransactionEntity?,
    defaultCurrency: String,
    onSave: (BudgetTransactionEntity) -> Unit,
    onDelete: (BudgetTransactionEntity) -> Unit
) {
    var isIncome by remember { mutableStateOf(existing?.isIncome ?: false) }
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var amountText by remember {
        mutableStateOf(existing?.let { String.format(Locale.US, "%.2f", it.amount) } ?: "")
    }
    var category by remember { mutableStateOf(existing?.category ?: "Groceries") }
    val categories = listOf("Groceries", "Fuel", "Card", "Dining", "Bills", "Salary", "Transfer", "General")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = if (existing == null) "Add transaction" else "Edit transaction",
                color = TextMain,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (existing != null) {
                IconButton(onClick = { onDelete(existing) }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = DangerRed)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !isIncome,
                onClick = { isIncome = false },
                label = { Text("Money out") }
            )
            FilterChip(
                selected = isIncome,
                onClick = { isIncome = true; if (category == "Groceries") category = "Salary" },
                label = { Text("Money in") }
            )
        }

        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("Title (e.g. Groceries, Salary, Fuel)") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.White, unfocusedBorderColor = CardBorder),
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text("Amount ($defaultCurrency)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.White, unfocusedBorderColor = CardBorder),
            modifier = Modifier.fillMaxWidth()
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(categories) { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = {
                        category = cat
                        if (title.isBlank()) title = cat
                    },
                    label = { Text(cat, fontSize = 12.sp) }
                )
            }
        }

        Button(
            onClick = {
                val amt = amountText.replace(",", "").toDoubleOrNull() ?: 0.0
                if (amt <= 0.0) return@Button
                onSave(
                    BudgetTransactionEntity(
                        id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                        title = title.trim().ifBlank { category },
                        category = category,
                        amount = amt,
                        isIncome = isIncome,
                        currency = existing?.currency ?: defaultCurrency,
                        source = existing?.source ?: "Manual",
                        sender = existing?.sender,
                        timestampMillis = existing?.timestampMillis ?: System.currentTimeMillis()
                    )
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text("Save transaction", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun categoryIcon(category: String): ImageVector = when (category) {
    "Salary" -> Icons.Default.Work
    "Groceries" -> Icons.Default.ShoppingCart
    "Fuel" -> Icons.Default.LocalGasStation
    "Dining" -> Icons.Default.Restaurant
    "Bills" -> Icons.Default.ReceiptLong
    "Transfer" -> Icons.Default.SwapHoriz
    else -> Icons.Default.CreditCard
}

private fun formatAmount(value: Double, currency: String): String {
    return String.format(Locale.US, "%s %,.2f", currency, kotlin.math.abs(value))
}

private fun formatSigned(value: Double, currency: String): String {
    val sign = if (value >= 0.0) "+" else "−"
    return "$sign${formatAmount(value, currency)}"
}
