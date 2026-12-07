package com.codelinecore.forgesentinel.crewroster

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CrewRosterDao {
    @Query("SELECT * FROM fs_roster_entries ORDER BY startMillis ASC")
    fun observeAllEntries(): Flow<List<RosterEntryEntity>>

    @Query("SELECT * FROM fs_roster_entries ORDER BY startMillis ASC")
    suspend fun getAllEntriesOnce(): List<RosterEntryEntity>

    @Query("SELECT * FROM fs_roster_entries WHERE id = :id LIMIT 1")
    suspend fun getEntryById(id: String): RosterEntryEntity?

    @Query("SELECT * FROM fs_roster_entries WHERE rosterDedupeId = :dedupeId LIMIT 1")
    suspend fun getByDedupeId(dedupeId: String): RosterEntryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntry(entry: RosterEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntries(entries: List<RosterEntryEntity>)

    @Query("DELETE FROM fs_roster_entries WHERE id = :id")
    suspend fun deleteEntry(id: String)

    // Attachments
    @Query("SELECT * FROM fs_roster_attachments WHERE rosterEntryId = :entryId ORDER BY addedAtMillis DESC")
    fun observeAttachments(entryId: String): Flow<List<EventAttachmentEntity>>

    @Query("SELECT * FROM fs_roster_attachments WHERE rosterEntryId = :entryId ORDER BY addedAtMillis DESC")
    suspend fun getAttachmentsOnce(entryId: String): List<EventAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAttachment(item: EventAttachmentEntity)

    @Query("DELETE FROM fs_roster_attachments WHERE id = :id")
    suspend fun deleteAttachment(id: String)

    // Checklists
    @Query("SELECT * FROM fs_roster_checklists WHERE rosterEntryId = :entryId ORDER BY isChecked ASC, category ASC")
    fun observeChecklist(entryId: String): Flow<List<ChecklistItemEntity>>

    @Query("SELECT * FROM fs_roster_checklists WHERE rosterEntryId = :entryId")
    suspend fun getChecklistOnce(entryId: String): List<ChecklistItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChecklistItems(items: List<ChecklistItemEntity>)

    @Query("UPDATE fs_roster_checklists SET isChecked = :checked WHERE id = :id")
    suspend fun setChecklistChecked(id: String, checked: Boolean)

    // Household config
    @Query("SELECT * FROM fs_household_config WHERE id = 1 LIMIT 1")
    fun observeConfig(): Flow<HouseholdConfigEntity?>

    @Query("SELECT * FROM fs_household_config WHERE id = 1 LIMIT 1")
    suspend fun getConfigOnce(): HouseholdConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConfig(config: HouseholdConfigEntity)
}
