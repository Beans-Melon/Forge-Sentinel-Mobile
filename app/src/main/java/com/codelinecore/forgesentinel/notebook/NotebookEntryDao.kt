package com.codelinecore.forgesentinel.notebook

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NotebookEntryDao {
    @Query("SELECT * FROM fs_notebook_entries ORDER BY isPinned DESC, CASE WHEN triggerAtMillis IS NULL THEN 1 ELSE 0 END ASC, triggerAtMillis ASC, updatedAtMillis DESC")
    fun observeAll(): Flow<List<NotebookEntryEntity>>

    @Query("SELECT * FROM fs_notebook_entries ORDER BY isPinned DESC, CASE WHEN triggerAtMillis IS NULL THEN 1 ELSE 0 END ASC, triggerAtMillis ASC, updatedAtMillis DESC")
    suspend fun getAllOnce(): List<NotebookEntryEntity>

    @Query("SELECT * FROM fs_notebook_entries WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NotebookEntryEntity?

    @Query("SELECT * FROM fs_notebook_entries WHERE triggerAtMillis IS NOT NULL AND isCompleted = 0 AND (emailStatus = 'ARMED' OR emailStatus = 'PRE_ALERT' OR isEmailArmed = 0)")
    suspend fun getScheduledEntries(): List<NotebookEntryEntity>

    @Query("SELECT * FROM fs_notebook_entries WHERE isCompleted = 0 AND (isPinned = 1 OR triggerAtMillis IS NOT NULL) ORDER BY isPinned DESC, triggerAtMillis ASC LIMIT :limit")
    suspend fun getWidgetEntries(limit: Int = 6): List<NotebookEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: NotebookEntryEntity)

    @Query("DELETE FROM fs_notebook_entries WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE fs_notebook_entries SET emailStatus = :status, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun updateEmailStatus(id: String, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE fs_notebook_entries SET isCompleted = :completed, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun updateCompleted(id: String, completed: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE fs_notebook_entries SET calendarEventId = :eventId, updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun updateCalendarEventId(id: String, eventId: Long?, updatedAt: Long = System.currentTimeMillis())
}
