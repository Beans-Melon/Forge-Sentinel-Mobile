package com.codelinecore.forgesentinel.notebook

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.codelinecore.forgesentinel.MainActivity
import com.codelinecore.forgesentinel.WidgetAppearancePrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val WBg = Color(0xFF0B0D10)
private val WCard = Color(0xFF14181F)
private val WText = Color(0xFFF5F7FA)
private val WMuted = Color(0xFF8B93A4)
private val WOrange = Color(0xFFFF6B00)
private val WCyan = Color(0xFF38BDF8)

class FsNotebookWidget : GlanceAppWidget() {

    companion object {
        private val SMALL_2X2 = DpSize(140.dp, 140.dp)
        private val LARGE_4X3 = DpSize(250.dp, 180.dp)
        val PARAM_ENTRY_ID = ActionParameters.Key<String>("entry_id")
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SMALL_2X2, LARGE_4X3))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val entries = NotebookDatabase.getInstance(context).entryDao().getWidgetEntries(6)
        val nextTrigger = entries.filter { it.triggerAtMillis != null }.minByOrNull { it.triggerAtMillis!! }
        val opacity = WidgetAppearancePrefs.getNotebookOpacity(context)
        val bgCol = WidgetAppearancePrefs.withOpacity(WBg, opacity)
        val cardCol = WidgetAppearancePrefs.withOpacity(WCard, opacity)

        provideContent {
            val size = LocalSize.current
            val isCompact = size.width < LARGE_4X3.width || size.height < LARGE_4X3.height
            val composerIntent = Intent(context, WidgetQuickAddNotebookActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            }

            if (isCompact) {
                CompactWidgetView(nextTrigger, composerIntent, bgCol)
            } else {
                ExpandedWidgetView(entries, composerIntent, bgCol, cardCol)
            }
        }
    }

    @Composable
    private fun CompactWidgetView(nextTrigger: NotebookEntryEntity?, composerIntent: Intent, bgCol: Color) {
        val fmt = SimpleDateFormat("MMM d · HH:mm", Locale.US)
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bgCol)
                .cornerRadius(14.dp)
                .padding(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "FS NOTEBOOK",
                    style = TextStyle(color = ColorProvider(WOrange), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight()
                )
                Text(
                    text = "+ Note",
                    style = TextStyle(color = ColorProvider(Color.Black), fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier
                        .background(WOrange)
                        .cornerRadius(6.dp)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .clickable(actionStartActivity(composerIntent))
                )
            }
            Spacer(GlanceModifier.height(8.dp))
            if (nextTrigger != null) {
                Text(
                    text = if (nextTrigger.isEmailArmed) "ARMED EMAIL" else "NEXT TRIGGER",
                    style = TextStyle(color = ColorProvider(WMuted), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                )
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = nextTrigger.title,
                    style = TextStyle(color = ColorProvider(WText), fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    maxLines = 2
                )
                Spacer(GlanceModifier.height(4.dp))
                nextTrigger.triggerAtMillis?.let {
                    Text(
                        text = fmt.format(Date(it)),
                        style = TextStyle(color = ColorProvider(if (nextTrigger.syncToCalendar) WCyan else WOrange), fontSize = 11.sp)
                    )
                }
            } else {
                Text(
                    text = "No upcoming triggers",
                    style = TextStyle(color = ColorProvider(WMuted), fontSize = 11.sp)
                )
            }
        }
    }

    @Composable
    private fun ExpandedWidgetView(entries: List<NotebookEntryEntity>, composerIntent: Intent, bgCol: Color, cardCol: Color) {
        val fmt = SimpleDateFormat("MMM d HH:mm", Locale.US)
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(bgCol)
                .cornerRadius(14.dp)
                .padding(12.dp)
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "FS NOTEBOOK",
                    style = TextStyle(color = ColorProvider(WOrange), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight()
                )
                Text(
                    text = "+ Note",
                    style = TextStyle(color = ColorProvider(Color.Black), fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier
                        .background(WOrange)
                        .cornerRadius(8.dp)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clickable(actionStartActivity(composerIntent))
                )
            }
            Spacer(GlanceModifier.height(8.dp))

            if (entries.isEmpty()) {
                Text(
                    text = "Tap + Note to add a pinned note or armed reminder.",
                    style = TextStyle(color = ColorProvider(WMuted), fontSize = 11.sp)
                )
            } else {
                entries.take(4).forEach { item ->
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .background(cardCol)
                            .cornerRadius(8.dp)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (item.isCompleted) "☑" else "☐",
                            style = TextStyle(color = ColorProvider(WOrange), fontSize = 14.sp),
                            modifier = GlanceModifier
                                .padding(end = 6.dp)
                                .clickable(
                                    actionRunCallback<ToggleNotebookCompleteAction>(
                                        actionParametersOf(PARAM_ENTRY_ID to item.id)
                                    )
                                )
                        )
                        Column(modifier = GlanceModifier.defaultWeight()) {
                            Text(
                                text = item.title,
                                style = TextStyle(color = ColorProvider(WText), fontSize = 12.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1
                            )
                            val sub = buildString {
                                if (item.triggerAtMillis != null) append(fmt.format(Date(item.triggerAtMillis)))
                                if (item.isEmailArmed) {
                                    if (isNotEmpty()) append(" · ")
                                    append("EMAIL ${item.emailStatus}")
                                }
                            }
                            if (sub.isNotEmpty()) {
                                Text(
                                    text = sub,
                                    style = TextStyle(
                                        color = ColorProvider(if (item.syncToCalendar) WCyan else WMuted),
                                        fontSize = 10.sp
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                    Spacer(GlanceModifier.height(4.dp))
                }
            }
        }
    }
}

class ToggleNotebookCompleteAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val entryId = parameters[FsNotebookWidget.PARAM_ENTRY_ID] ?: return
        val dao = NotebookDatabase.getInstance(context).entryDao()
        val existing = dao.getById(entryId) ?: return
        val nextDone = !existing.isCompleted
        dao.updateCompleted(entryId, nextDone)
        if (nextDone) {
            EmailDispatchScheduler.cancelEntry(context, entryId)
        } else {
            EmailDispatchScheduler.scheduleEntry(context, existing.copy(isCompleted = false))
        }
        FsNotebookWidget().updateAll(context)
    }
}
