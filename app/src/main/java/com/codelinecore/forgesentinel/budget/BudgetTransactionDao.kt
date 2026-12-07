package com.codelinecore.forgesentinel.budget

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetTransactionDao {
    @Query("SELECT * FROM fs_budget_transactions ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<BudgetTransactionEntity>>

    @Query("SELECT * FROM fs_budget_transactions WHERE timestampMillis >= :startMillis AND timestampMillis < :endMillis ORDER BY timestampMillis DESC")
    suspend fun getForRange(startMillis: Long, endMillis: Long): List<BudgetTransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: BudgetTransactionEntity)

    @Query("DELETE FROM fs_budget_transactions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM fs_budget_transactions")
    suspend fun clearAll()
}
