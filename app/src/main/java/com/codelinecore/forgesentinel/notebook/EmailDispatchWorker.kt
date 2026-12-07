package com.codelinecore.forgesentinel.notebook

import android.content.Context
import android.util.Base64
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Properties
import javax.mail.Authenticator
import javax.mail.Message
import javax.mail.PasswordAuthentication
import javax.mail.Session
import javax.mail.Transport
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage

class EmailDispatchWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val entryId = inputData.getString(NotebookAlarmReceiver.EXTRA_ENTRY_ID) ?: return Result.failure()
        val dao = NotebookDatabase.getInstance(applicationContext).entryDao()
        val entry = dao.getById(entryId) ?: return Result.success()

        if (!entry.isEmailArmed ||
            entry.emailStatus == NotebookEmailStatus.CANCELLED ||
            entry.emailStatus == NotebookEmailStatus.SENT
        ) {
            return Result.success()
        }

        val to = entry.emailTo?.trim().orEmpty()
        if (to.isEmpty()) {
            dao.updateEmailStatus(entryId, NotebookEmailStatus.FAILED)
            FsNotebookWidget().updateAll(applicationContext)
            return Result.failure()
        }

        val subject = entry.emailSubject?.takeIf { it.isNotBlank() } ?: entry.title.ifBlank { "FS Notebook" }
        val body = entry.emailBody?.takeIf { it.isNotBlank() } ?: entry.body
        val cc = entry.emailCc?.trim().orEmpty()
        val settings = NotebookSettingsStore(applicationContext).load()

        return try {
            if (settings.backend == NotebookMailSettings.BACKEND_GMAIL_API) {
                sendViaGmailApi(settings, to, cc, subject, body)
            } else {
                sendViaSmtp(settings, to, cc, subject, body)
            }

            val nextAt = entry.triggerAtMillis?.let {
                EmailDispatchScheduler.computeNextRepeatMillis(it, entry.repeatRule)
            }
            if (nextAt != null) {
                val nextEntry = entry.copy(
                    triggerAtMillis = nextAt,
                    emailStatus = NotebookEmailStatus.ARMED,
                    updatedAtMillis = System.currentTimeMillis()
                )
                dao.upsert(nextEntry)
                EmailDispatchScheduler.scheduleEntry(applicationContext, nextEntry)
            } else {
                dao.updateEmailStatus(entryId, NotebookEmailStatus.SENT)
            }
            FsNotebookWidget().updateAll(applicationContext)
            Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                dao.updateEmailStatus(entryId, NotebookEmailStatus.FAILED)
                FsNotebookWidget().updateAll(applicationContext)
                Result.failure()
            }
        }
    }

    private fun sendViaSmtp(
        s: NotebookMailSettings,
        to: String,
        cc: String,
        subject: String,
        body: String
    ) {
        require(s.smtpHost.isNotBlank() && s.smtpUsername.isNotBlank() && s.smtpPassword.isNotBlank()) {
            "SMTP credentials not configured"
        }
        val props = Properties().apply {
            put("mail.smtp.auth", "true")
            put("mail.smtp.host", s.smtpHost)
            put("mail.smtp.port", s.smtpPort.toString())
            put("mail.smtp.connectiontimeout", "10000")
            put("mail.smtp.timeout", "10000")
            if (s.smtpUseSsl) {
                put("mail.smtp.ssl.enable", "true")
                put("mail.smtp.socketFactory.port", s.smtpPort.toString())
                put("mail.smtp.socketFactory.class", "javax.net.ssl.SSLSocketFactory")
            } else {
                put("mail.smtp.starttls.enable", "true")
            }
        }

        val session = Session.getInstance(props, object : Authenticator() {
            override fun getPasswordAuthentication(): PasswordAuthentication {
                return PasswordAuthentication(s.smtpUsername, s.smtpPassword)
            }
        })

        val msg = MimeMessage(session).apply {
            setFrom(InternetAddress(s.smtpFrom.ifBlank { s.smtpUsername }))
            setRecipients(Message.RecipientType.TO, InternetAddress.parse(to))
            if (cc.isNotBlank()) {
                setRecipients(Message.RecipientType.CC, InternetAddress.parse(cc))
            }
            setSubject(subject, "UTF-8")
            setText(body, "UTF-8")
        }
        Transport.send(msg)
    }

    private fun sendViaGmailApi(
        s: NotebookMailSettings,
        to: String,
        cc: String,
        subject: String,
        body: String
    ) {
        require(s.gmailOAuthToken.isNotBlank()) { "Gmail OAuth token not configured" }
        val rfc2822 = buildString {
            if (s.gmailFrom.isNotBlank()) append("From: ").append(s.gmailFrom).append("\r\n")
            append("To: ").append(to).append("\r\n")
            if (cc.isNotBlank()) append("Cc: ").append(cc).append("\r\n")
            append("Subject: ").append(subject).append("\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n\r\n")
            append(body)
        }
        val raw = Base64.encodeToString(
            rfc2822.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val payload = JSONObject().put("raw", raw).toString()

        val conn = (URL("https://gmail.googleapis.com/gmail/v1/users/me/messages/send").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Authorization", "Bearer ${s.gmailOAuthToken}")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }
        try {
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(payload) }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Gmail API HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
    }
}
