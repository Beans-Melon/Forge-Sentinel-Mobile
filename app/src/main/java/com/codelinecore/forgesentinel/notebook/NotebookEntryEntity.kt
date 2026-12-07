package com.codelinecore.forgesentinel.notebook

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

object NotebookRepeatRule {
    const val NONE = "NONE"
    const val DAILY = "DAILY"
    const val WEEKLY = "WEEKLY"
    const val MONTHLY = "MONTHLY"
    val ALL = listOf(NONE, DAILY, WEEKLY, MONTHLY)
}

object NotebookEmailStatus {
    const val NONE = "NONE"
    const val ARMED = "ARMED"
    const val PRE_ALERT = "PRE_ALERT"
    const val SENT = "SENT"
    const val FAILED = "FAILED"
    const val CANCELLED = "CANCELLED"
}

@Entity(tableName = "fs_notebook_entries")
data class NotebookEntryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val tags: String = "",
    val isPinned: Boolean = false,
    val isCompleted: Boolean = false,
    val triggerAtMillis: Long? = null,
    val repeatRule: String? = NotebookRepeatRule.NONE,
    val isEmailArmed: Boolean = false,
    val emailTo: String? = null,
    val emailCc: String? = null,
    val emailSubject: String? = null,
    val emailBody: String? = null,
    val emailStatus: String = NotebookEmailStatus.NONE,
    val syncToCalendar: Boolean = false,
    val calendarEventId: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)
