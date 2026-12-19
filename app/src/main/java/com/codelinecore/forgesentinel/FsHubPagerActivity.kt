package com.codelinecore.forgesentinel

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.codelinecore.forgesentinel.fscalendar.ui.calendar.FsCalendarActivity
import com.codelinecore.forgesentinel.notebook.FsNotebookActivity
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class FsHubPagerActivity : ComponentActivity() {
    companion object {
        internal const val EXTRA_PAGE = "fs_hub_start_page"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val order = WidgetAppearancePrefs.getHubOrder(this)
        val initialPage = order.indexOf(intent.getStringExtra(EXTRA_PAGE)).coerceAtLeast(0)
        setContent {
            val data by produceState<HubWidgetData?>(null) {
                value = loadHubWidgetData(this@FsHubPagerActivity)
            }
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFFF9A50),
                surface = Color(0xFF14181F),
                background = Color(0xFF101318)
            )) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    HubPager(order, initialPage, data, onClose = { finish() }) { page, snapshot ->
                        val destination = when (page) {
                            WidgetAppearancePrefs.WIDGET_CALENDAR -> Intent(this, FsCalendarActivity::class.java)
                            WidgetAppearancePrefs.WIDGET_BUDGET -> Intent(this, MainActivity::class.java)
                                .putExtra(MainActivity.EXTRA_OPEN_BUDGET, true)
                            WidgetAppearancePrefs.WIDGET_NOTEBOOK -> Intent(this, FsNotebookActivity::class.java)
                            else -> dailyBibleIntent(this, snapshot.bible)
                        }
                        startActivity(destination)
                    }
                }
            }
        }
    }
}

@Composable
private fun HubPager(
    order: List<String>,
    initialPage: Int,
    data: HubWidgetData?,
    onClose: () -> Unit,
    openPage: (String, HubWidgetData) -> Unit
) {
    val pager = rememberPagerState(initialPage = initialPage, pageCount = { order.size })
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("FS All-in-One Hub", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onClose) { Text("Close") }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            order.forEachIndexed { index, page ->
                FilterChip(
                    selected = pager.currentPage == index,
                    onClick = { scope.launch { pager.animateScrollToPage(index) } },
                    label = { Text(hubPageLabel(page)) }
                )
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().weight(1f)) { index ->
            val page = order[index]
            Card(Modifier.fillMaxSize().padding(top = 12.dp)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(hubPageLabel(page), style = MaterialTheme.typography.titleLarge)
                    if (data == null) {
                        Text("Loading…")
                    } else {
                        HubPagePreview(page, data)
                        Button(onClick = { openPage(page, data) }) { Text("Open ${hubPageLabel(page)}") }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubPagePreview(page: String, data: HubWidgetData) {
    when (page) {
        WidgetAppearancePrefs.WIDGET_CALENDAR -> {
            val calendar = data.calendar
            val dayStart = calendar.today.atStartOfDay(calendar.zone).toInstant().toEpochMilli()
            val events = calendar.events.asSequence().filter { it.endMillis > dayStart }
                .sortedBy { it.startMillis }.take(4).toList()
            val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            if (events.isEmpty()) Text("No upcoming events.")
            events.forEach {
                val date = Instant.ofEpochMilli(it.startMillis).atZone(calendar.zone).toLocalDate()
                Text("${it.title}\n${formatter.format(date)}")
            }
        }
        WidgetAppearancePrefs.WIDGET_BUDGET -> {
            if (data.budgetHidden) {
                Text("Balance hidden in widget settings.")
            } else {
                Text(String.format(Locale.getDefault(), "Spent this month · %s %,.2f", data.currency, data.spent))
                if (data.limit > 0) {
                    Text(String.format(Locale.getDefault(), "Monthly limit · %s %,.2f", data.currency, data.limit))
                }
            }
        }
        WidgetAppearancePrefs.WIDGET_NOTEBOOK -> {
            if (data.notes.isEmpty()) Text("No pinned notes or reminders yet.")
            data.notes.forEach { Text(it.title) }
        }
        WidgetAppearancePrefs.WIDGET_BIBLE -> {
            val verse = data.bible.verse
            if (verse == null) {
                Text("The daily verse is unavailable.")
            } else {
                Text("${verse.ref()} · ${data.bible.translation}", style = MaterialTheme.typography.titleMedium)
                Text(verse.text, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
