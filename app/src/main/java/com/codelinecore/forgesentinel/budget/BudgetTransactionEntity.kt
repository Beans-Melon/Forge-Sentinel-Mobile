package com.codelinecore.forgesentinel.budget

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "fs_budget_transactions")
data class BudgetTransactionEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val category: String = "General", // Salary, Groceries, Fuel, Card, Dining, Bills, Transfer, General
    val amount: Double,
    val isIncome: Boolean,
    val currency: String = "QAR",
    val source: String = "Manual", // "Manual" or "Bank SMS"
    val sender: String? = null,
    val timestampMillis: Long = System.currentTimeMillis()
)
