package com.codelinecore.forgesentinel.fscalendar.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        FsEventEntity::class,
        EventAttachmentEntity::class,
        ChecklistItemEntity::class,
        CalendarSettingsEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(FsCalendarConverters::class)
abstract class FsCalendarDatabase : RoomDatabase() {
    abstract fun dao(): FsCalendarDao

    companion object {
        @Volatile
        private var INSTANCE: FsCalendarDatabase? = null

        fun getInstance(context: Context): FsCalendarDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FsCalendarDatabase::class.java,
                    "fs_calendar_v2.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
