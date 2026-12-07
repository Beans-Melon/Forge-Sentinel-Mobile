package com.codelinecore.forgesentinel.notebook

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

data class NotebookMailSettings(
    val backend: String = BACKEND_SMTP, // SMTP or GMAIL_API
    val smtpHost: String = "smtp.gmail.com",
    val smtpPort: Int = 587,
    val smtpUseSsl: Boolean = false, // false = STARTTLS (587), true = SSL (465)
    val smtpUsername: String = "",
    val smtpPassword: String = "",
    val smtpFrom: String = "",
    val gmailOAuthToken: String = "",
    val gmailFrom: String = ""
) {
    companion object {
        const val BACKEND_SMTP = "SMTP"
        const val BACKEND_GMAIL_API = "GMAIL_API"
    }
}

class NotebookSettingsStore(context: Context) {
    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private fun createEncryptedPrefs(appCtx: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(appCtx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appCtx,
                "fs_notebook_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Throwable) {
            appCtx.getSharedPreferences("fs_notebook_fallback_prefs", Context.MODE_PRIVATE)
        }
    }

    fun load(): NotebookMailSettings {
        return NotebookMailSettings(
            backend = prefs.getString("backend", NotebookMailSettings.BACKEND_SMTP)
                ?: NotebookMailSettings.BACKEND_SMTP,
            smtpHost = prefs.getString("smtp_host", "smtp.gmail.com") ?: "smtp.gmail.com",
            smtpPort = prefs.getInt("smtp_port", 587),
            smtpUseSsl = prefs.getBoolean("smtp_ssl", false),
            smtpUsername = prefs.getString("smtp_user", "") ?: "",
            smtpPassword = prefs.getString("smtp_pass", "") ?: "",
            smtpFrom = prefs.getString("smtp_from", "") ?: "",
            gmailOAuthToken = prefs.getString("gmail_token", "") ?: "",
            gmailFrom = prefs.getString("gmail_from", "") ?: ""
        )
    }

    fun save(settings: NotebookMailSettings) {
        prefs.edit()
            .putString("backend", settings.backend)
            .putString("smtp_host", settings.smtpHost.trim())
            .putInt("smtp_port", settings.smtpPort)
            .putBoolean("smtp_ssl", settings.smtpUseSsl)
            .putString("smtp_user", settings.smtpUsername.trim())
            .putString("smtp_pass", settings.smtpPassword)
            .putString("smtp_from", settings.smtpFrom.trim())
            .putString("gmail_token", settings.gmailOAuthToken.trim())
            .putString("gmail_from", settings.gmailFrom.trim())
            .apply()
    }
}
