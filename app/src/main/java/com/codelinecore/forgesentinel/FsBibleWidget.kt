package com.codelinecore.forgesentinel

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal data class DailyBibleVerse(val verse: BibleEngine.VerseItem?, val translation: String)

private object DailyVerseCache {
    private var cachedDay: LocalDate? = null
    private var cached: DailyBibleVerse? = null

    @Synchronized
    fun read(context: Context): DailyBibleVerse {
        val engine = BibleEngine(context)
        val translation = engine.translation
        val today = LocalDate.now()
        cached?.let {
            if (cachedDay == today && it.translation == translation) return it
        }
        val result = DailyBibleVerse(engine.getDailyVerse(translation), translation)
        if (result.verse != null) {
            cachedDay = today
            cached = result
        }
        return result
    }
}

internal suspend fun loadDailyBibleVerse(context: Context): DailyBibleVerse =
    withContext(Dispatchers.IO) { DailyVerseCache.read(context) }

internal fun dailyBibleIntent(context: Context, daily: DailyBibleVerse): Intent =
    Intent(context, HolyBibleActivity::class.java).apply {
        daily.verse?.let { putExtra(HolyBibleActivity.EXTRA_WIDGET_VERSE, it.key()) }
    }

class FsBibleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FsBibleWidget()
}

class FsBibleWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val verse = loadDailyBibleVerse(context)
        val intent = dailyBibleIntent(context, verse)
        provideContent {
            Box(GlanceModifier.fillMaxSize().background(Color(0xFF14181F)).cornerRadius(18.dp).padding(12.dp)) {
                BibleVerseWidgetBody(verse, intent, LocalSize.current.height - 24.dp)
            }
        }
    }
}

@Composable
internal fun BibleVerseWidgetBody(
    daily: DailyBibleVerse,
    intent: Intent,
    availableHeight: androidx.compose.ui.unit.Dp = LocalSize.current.height - 58.dp
) {
    Column(GlanceModifier.fillMaxSize().clickable(actionStartActivity(intent))) {
        Text(
            text = daily.verse?.let { "${it.ref()} · ${daily.translation}" } ?: "Open FS Bible",
            style = TextStyle(color = ColorProvider(Color(0xFFFF9A50)), fontWeight = FontWeight.Bold, fontSize = 12.sp),
            maxLines = 1
        )
        daily.verse?.let {
            Text(
                text = it.text,
                modifier = GlanceModifier.padding(top = 5.dp),
                style = TextStyle(color = ColorProvider(Color(0xFFF5F7FA)), fontSize = 13.sp),
                maxLines = ((availableHeight.value - 26) / 18).toInt().coerceIn(1, 12)
            )
        }
    }
}
