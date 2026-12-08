package com.codelinecore.forgesentinel.fscalendar.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FsCalendarDao {
    @Query("SELECT * FROM fs_calendar_events ORDER BY startMillis ASC")
    fun observeAllEvents(): Flow<List<FsEventEntity>>

    @Query("SELECT * FROM fs_calendar_events ORDER BY startMillis ASC")
    suspend fun getAllEventsOnce(): List<FsEventEntity>

    @Query("SELECT * FROM fs_calendar_events WHERE id = :id LIMIT 1")
    suspend fun getEventById(id: String): FsEventEntity?

    @Query("SELECT * FROM fs_calendar_events WHERE dedupeKey = :dedupeKey LIMIT 1")
    suspend fun getEventByDedupeKey(dedupeKey: String): FsEventEntity?

    @Query("SELECT * FROM fs_calendar_events WHERE calendarEventId = :calEventId LIMIT 1")
    suspend fun getEventByCalendarEventId(calEventId: Long): FsEventEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvent(event: FsEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvents(events: List<FsEventEntity>)

    @Query("DELETE FROM fs_calendar_events WHERE id = :id")
    suspend fun deleteEvent(id: String)

    // Attachments
    @Query("SELECT * FROM fs_calendar_attachments WHERE eventId = :eventId ORDER BY addedAtMillis DESC")
    fun observeAttachments(eventId: String): Flow<List<EventAttachmentEntity>>

    @Query("SELECT * FROM fs_calendar_attachments WHERE eventId = :eventId ORDER BY addedAtMillis DESC")
    suspend fun getAttachmentsOnce(eventId: String): List<EventAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachment(item: EventAttachmentEntity)

    @Query("DELETE FROM fs_calendar_attachments WHERE id = :id")
    suspend fun deleteAttachment(id: String)

    // Checklists
    @Query("SELECT * FROM fs_calendar_checklists WHERE eventId = :eventId ORDER BY isChecked ASC, category ASC")
    fun observeChecklist(eventId: String): Flow<List<ChecklistItemEntity>>

    @Query("SELECT * FROM fs_calendar_checklists WHERE eventId = :eventId")
    suspend fun getChecklistOnce(eventId: String): List<ChecklistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecklistItems(items: List<ChecklistItemEntity>)

    @Query("UPDATE fs_calendar_checklists SET isChecked = :checked WHERE id = :id")
    suspend fun setChecklistChecked(id: String, checked: Boolean)

    // Settings
    @Query("SELECT * FROM fs_calendar_settings WHERE id = 1 LIMIT 1")
    fun observeSettings(): Flow<CalendarSettingsEntity?>

    @Query("SELECT * FROM fs_calendar_settings WHERE id = 1 LIMIT 1")
    suspend fun getSettingsOnce(): CalendarSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: CalendarSettingsEntity)
}
