package com.codelinecore.forgesentinel.fscalendar.data.local

import androidx.room.TypeConverter

class FsCalendarConverters {
    @TypeConverter
    fun fromStringList(value: List<String>?): String = value?.joinToString("|") ?: ""

    @TypeConverter
    fun toStringList(value: String?): List<String> =
        if (value.isNullOrBlank()) emptyList() else value.split("|").filter { it.isNotBlank() }
}
