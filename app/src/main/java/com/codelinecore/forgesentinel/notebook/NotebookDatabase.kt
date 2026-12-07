package com.codelinecore.forgesentinel.notebook

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [NotebookEntryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class NotebookDatabase : RoomDatabase() {
    abstract fun entryDao(): NotebookEntryDao

    companion object {
        @Volatile
        private var INSTANCE: NotebookDatabase? = null

        fun getInstance(context: Context): NotebookDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    NotebookDatabase::class.java,
                    "fs_notebook.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
