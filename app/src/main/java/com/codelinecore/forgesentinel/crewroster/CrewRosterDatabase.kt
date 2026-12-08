package com.codelinecore.forgesentinel.crewroster

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RosterEntryEntity::class,
        EventAttachmentEntity::class,
        ChecklistItemEntity::class,
        HouseholdConfigEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class CrewRosterDatabase : RoomDatabase() {
    abstract fun dao(): CrewRosterDao
    fun crewRosterDao(): CrewRosterDao = dao()

    companion object {
        @Volatile
        private var INSTANCE: CrewRosterDatabase? = null

        fun getInstance(context: Context): CrewRosterDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CrewRosterDatabase::class.java,
                    "fs_crew_roster.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
