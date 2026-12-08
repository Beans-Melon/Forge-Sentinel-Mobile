package com.codelinecore.forgesentinel.fscalendar.data.sync

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.codelinecore.forgesentinel.fscalendar.data.local.EventAttachmentEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class EventAttachmentVault(private val context: Context) {

    private val dao = FsCalendarDatabase.getInstance(context).dao()

    private fun vaultDir(): File {
        val dir = File(context.filesDir, "fs_calendar_vault")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun attachUri(eventId: String, uri: Uri, overrideName: String? = null): EventAttachmentEntity? =
        withContext(Dispatchers.IO) {
            val cr = context.contentResolver
            val mime = cr.getType(uri) ?: "image/jpeg"
            val displayName = overrideName ?: resolveName(uri) ?: "pass_${System.currentTimeMillis()}"
            val ext = when {
                mime.contains("pdf") -> ".pdf"
                mime.contains("png") -> ".png"
                else -> ".jpg"
            }
            val destFile = File(vaultDir(), "${UUID.randomUUID()}$ext")
            return@withContext try {
                cr.openInputStream(uri)?.use { input ->
                    FileOutputStream(destFile).use { output -> input.copyTo(output) }
                } ?: return@withContext null

                val entity = EventAttachmentEntity(
                    eventId = eventId,
                    displayName = displayName,
                    mimeType = mime,
                    localPath = destFile.absolutePath
                )
                dao.upsertAttachment(entity)
                entity
            } catch (_: Exception) {
                destFile.delete()
                null
            }
        }

    suspend fun delete(attachment: EventAttachmentEntity) = withContext(Dispatchers.IO) {
        runCatching { File(attachment.localPath).delete() }
        dao.deleteAttachment(attachment.id)
    }

    private fun resolveName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
