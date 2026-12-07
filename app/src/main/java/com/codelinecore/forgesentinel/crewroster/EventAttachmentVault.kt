package com.codelinecore.forgesentinel.crewroster

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class EventAttachmentVault(private val context: Context) {

    private val dao = CrewRosterDatabase.getInstance(context).crewRosterDao()

    private fun vaultDir(): File {
        val dir = File(context.filesDir, "fs_calendar_vault")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun importDocument(rosterEntryId: String, uri: Uri): EventAttachmentEntity? = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        val mime = cr.getType(uri) ?: "application/octet-stream"
        val displayName = resolveDisplayName(uri) ?: "pass_${System.currentTimeMillis()}"
        val ext = when {
            mime.contains("pdf") -> ".pdf"
            mime.contains("png") -> ".png"
            mime.contains("jpeg") || mime.contains("jpg") -> ".jpg"
            else -> ""
        }
        val safeName = "${UUID.randomUUID()}$ext"
        val destFile = File(vaultDir(), safeName)

        return@withContext try {
            cr.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null

            val entity = EventAttachmentEntity(
                rosterEntryId = rosterEntryId,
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

    suspend fun deleteAttachment(attachment: EventAttachmentEntity) = withContext(Dispatchers.IO) {
        runCatching { File(attachment.localPath).delete() }
        dao.deleteAttachment(attachment.id)
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
