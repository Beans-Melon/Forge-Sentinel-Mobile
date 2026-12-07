package com.codelinecore.forgesentinel.crewroster

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.codelinecore.forgesentinel.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DohaCommuteEstimate(
    val originLabel: String,
    val destinationLabel: String,
    val driveMinutes: Int,
    val bufferMinutes: Int,
    val leaveByTimeFormatted: String,
    val isLiveTraffic: Boolean
)

object DohaCommuteTracker {

    private const val DOH_AIRPORT = "Hamad International Airport, Doha, Qatar"
    private const val DEFAULT_FALLBACK_DRIVE_MIN = 22
    private const val AIRPORT_BUFFER_MIN = 15

    suspend fun estimateDriveToDoh(
        originLabel: String,
        targetArrivalMillis: Long,
        googleRoutesApiKey: String,
        baseTimeZone: String = "Asia/Qatar"
    ): DohaCommuteEstimate = withContext(Dispatchers.IO) {
        var driveMinutes = DEFAULT_FALLBACK_DRIVE_MIN
        var isLive = false

        if (googleRoutesApiKey.isNotBlank()) {
            runCatching {
                val orig = URLEncoder.encode(originLabel, "UTF-8")
                val dest = URLEncoder.encode(DOH_AIRPORT, "UTF-8")
                val key = URLEncoder.encode(googleRoutesApiKey, "UTF-8")
                val url = URL(
                    "https://maps.googleapis.com/maps/api/distancematrix/json?origins=$orig&destinations=$dest&departure_time=now&key=$key"
                )
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                if (conn.responseCode in 200..299) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                    val json = JSONObject(body)
                    val elem = json.optJSONArray("rows")
                        ?.optJSONObject(0)
                        ?.optJSONArray("elements")
                        ?.optJSONObject(0)
                    val sec = elem?.optJSONObject("duration_in_traffic")?.optInt("value")
                        ?: elem?.optJSONObject("duration")?.optInt("value")
                    if (sec != null && sec > 0) {
                        driveMinutes = (sec / 60).coerceAtLeast(10)
                        isLive = true
                    }
                }
                conn.disconnect()
            }
        }

        val leaveAt = targetArrivalMillis - (driveMinutes + AIRPORT_BUFFER_MIN) * 60_000L
        val fmt = SimpleDateFormat("HH:mm", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(baseTimeZone)
        }

        DohaCommuteEstimate(
            originLabel = originLabel,
            destinationLabel = "Hamad Intl Airport (DOH)",
            driveMinutes = driveMinutes,
            bufferMinutes = AIRPORT_BUFFER_MIN,
            leaveByTimeFormatted = fmt.format(Date(leaveAt)),
            isLiveTraffic = isLive
        )
    }

    fun postLeaveForDohNotification(context: Context, estimate: DohaCommuteEstimate, flightLabel: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ArrivalAlertWorker.CHANNEL_ID,
                "FS CALENDAR Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            nm.createNotificationChannel(channel)
        }

        val intent = Intent(context, FsCalendarActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            9402,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val trafficTag = if (estimate.isLiveTraffic) "Live traffic" else "Est. drive"
        val body = "$trafficTag: ${estimate.driveMinutes}m from ${estimate.originLabel} to DOH (+${estimate.bufferMinutes}m buffer). Leave by ${estimate.leaveByTimeFormatted} for $flightLabel."

        val notif = NotificationCompat.Builder(context, ArrivalAlertWorker.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fs)
            .setContentTitle("🚗 Time to Leave for DOH — FS CALENDAR")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        nm.notify(9402, notif)
    }
}
