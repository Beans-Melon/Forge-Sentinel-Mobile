package com.codelinecore.forgesentinel.notebook

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val ObsidianBg = Color(0xFF0B0D10)
private val ElevatedCard = Color(0xFF14181F)
private val BorderSubtle = Color(0xFF232A36)
private val TextPrimary = Color(0xFFF5F7FA)
private val TextMuted = Color(0xFF8B93A4)
private val ArmedOrange = Color(0xFFFF6B00)
private val CalendarCyan = Color(0xFF38BDF8)
private val StatusGreen = Color(0xFF2ECC71)
private val StatusRed = Color(0xFFE74C3C)

private enum class NotebookFilter(val label: String) {
    ALL("All"),
    REMINDERS("Reminders"),
    ARMED_EMAILS("Armed Emails"),
    PINNED("Pinned")
}

class FsNotebookActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_COMPOSER = "open_composer"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF0B0D10.toInt()
        window.navigationBarColor = 0xFF0B0D10.toInt()
        val openComposerOnLaunch = intent?.getBooleanExtra(EXTRA_OPEN_COMPOSER, false) == true

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = ArmedOrange,
                    secondary = CalendarCyan,
                    background = ObsidianBg,
                    surface = ElevatedCard,
                    onPrimary = Color.Black,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                FsNotebookScreen(
                    initialOpenComposer = openComposerOnLaunch,
                    onBack = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FsNotebookScreen(
    initialOpenComposer: Boolean,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { NotebookDatabase.getInstance(ctx).entryDao() }
    val settingsStore = remember { NotebookSettingsStore(ctx) }

    val entries by dao.observeAll().collectAsState(initial = emptyList())
    var activeFilter by remember { mutableStateOf(NotebookFilter.ALL) }
    var editingEntry by remember { mutableStateOf<NotebookEntryEntity?>(null) }
    var showComposer by remember { mutableStateOf(initialOpenComposer) }
    var showSettings by remember { mutableStateOf(false) }

    val nowCal = remember { Calendar.getInstance() }
    var calYear by remember { mutableIntStateOf(nowCal.get(Calendar.YEAR)) }
    var calMonth by remember { mutableIntStateOf(nowCal.get(Calendar.MONTH)) }
    var selectedDayOfMonth by remember { mutableStateOf<Int?>(null) }
    var externalEvents by remember { mutableStateOf<List<ExternalCalendarEvent>>(emptyList()) }

    val calPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        scope.launch {
            externalEvents = withContext(Dispatchers.IO) {
                CalendarSyncManager.readExternalEventsForMonth(ctx, calYear, calMonth)
            }
        }
    }

    LaunchedEffect(calYear, calMonth) {
        externalEvents = withContext(Dispatchers.IO) {
            CalendarSyncManager.readExternalEventsForMonth(ctx, calYear, calMonth)
        }
    }

    val filteredEntries = remember(entries, activeFilter, selectedDayOfMonth, calYear, calMonth) {
        entries.filter { e ->
            val filterMatch = when (activeFilter) {
                NotebookFilter.ALL -> true
                NotebookFilter.REMINDERS -> e.triggerAtMillis != null
                NotebookFilter.ARMED_EMAILS -> e.isEmailArmed
                NotebookFilter.PINNED -> e.isPinned
            }
            val dayMatch = if (selectedDayOfMonth == null) {
                true
            } else {
                val t = e.triggerAtMillis
                if (t == null) false else {
                    val c = Calendar.getInstance().apply { timeInMillis = t }
                    c.get(Calendar.YEAR) == calYear &&
                        c.get(Calendar.MONTH) == calMonth &&
                        c.get(Calendar.DAY_OF_MONTH) == selectedDayOfMonth
                }
            }
            filterMatch && dayMatch
        }
    }

    val selectedDayExternalEvents = remember(externalEvents, selectedDayOfMonth, calYear, calMonth) {
        if (selectedDayOfMonth == null) emptyList()
        else externalEvents.filter { ev ->
            val c = Calendar.getInstance().apply { timeInMillis = ev.startMillis }
            c.get(Calendar.YEAR) == calYear &&
                c.get(Calendar.MONTH) == calMonth &&
                c.get(Calendar.DAY_OF_MONTH) == selectedDayOfMonth
        }
    }

    Scaffold(
        containerColor = ObsidianBg,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ObsidianBg)
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Column(modifier = Modifier.weight(1f).padding(start = 6.dp)) {
                    Text("FS NOTEBOOK", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("NOTES · TRIGGERS · EMAIL · CALENDAR", color = TextMuted, fontSize = 10.sp)
                }
                IconButton(onClick = { showSettings = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = TextMuted)
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = {
                        editingEntry = null
                        showComposer = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ArmedOrange, contentColor = Color.Black),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Entry", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            item {
                MonthlyDotMatrixCalendar(
                    year = calYear,
                    monthZeroBased = calMonth,
                    selectedDay = selectedDayOfMonth,
                    entries = entries,
                    externalEvents = externalEvents,
                    hasCalendarPerm = CalendarSyncManager.hasPermissions(ctx),
                    onPrevMonth = {
                        selectedDayOfMonth = null
                        if (calMonth == 0) {
                            calMonth = 11; calYear -= 1
                        } else calMonth -= 1
                    },
                    onNextMonth = {
                        selectedDayOfMonth = null
                        if (calMonth == 11) {
                            calMonth = 0; calYear += 1
                        } else calMonth += 1
                    },
                    onSelectDay = { d ->
                        selectedDayOfMonth = if (selectedDayOfMonth == d) null else d
                    },
                    onRequestCalendarPerm = {
                        calPermLauncher.launch(
                            arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                        )
                    }
                )
            }

            if (selectedDayExternalEvents.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElevatedCard)
                            .border(1.dp, CalendarCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Text("GOOGLE CALENDAR EVENTS", color = CalendarCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        val tf = remember { SimpleDateFormat("HH:mm", Locale.US) }
                        selectedDayExternalEvents.forEach { ev ->
                            Text(
                                text = "• ${tf.format(Date(ev.startMillis))}  ${ev.title} (${ev.calendarName})",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(NotebookFilter.entries) { filter ->
                        val selected = activeFilter == filter
                        FilterChip(
                            selected = selected,
                            onClick = { activeFilter = filter },
                            label = { Text(filter.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = ElevatedCard,
                                labelColor = TextMuted,
                                selectedContainerColor = ArmedOrange.copy(alpha = 0.18f),
                                selectedLabelColor = ArmedOrange
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = BorderSubtle,
                                selectedBorderColor = ArmedOrange
                            )
                        )
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElevatedCard)
                            .border(1.dp, BorderSubtle, RoundedCornerShape(12.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (selectedDayOfMonth != null) "No FS Notebook entries on this day." else "No entries yet. Tap + Entry to create a note, reminder, or armed email.",
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                items(filteredEntries, key = { it.id }) { entry ->
                    NotebookEntryCard(
                        entry = entry,
                        onToggleComplete = {
                            scope.launch(Dispatchers.IO) {
                                val nextDone = !entry.isCompleted
                                dao.updateCompleted(entry.id, nextDone)
                                if (nextDone) EmailDispatchScheduler.cancelEntry(ctx, entry.id)
                                else EmailDispatchScheduler.scheduleEntry(ctx, entry.copy(isCompleted = false))
                                FsNotebookWidget().updateAll(ctx)
                            }
                        },
                        onClick = {
                            editingEntry = entry
                            showComposer = true
                        }
                    )
                }
            }
        }
    }

    if (showComposer) {
        ModalBottomSheet(
            onDismissRequest = { showComposer = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ElevatedCard
        ) {
            UnifiedEntryComposer(
                existing = editingEntry,
                onRequestCalendarPerm = {
                    calPermLauncher.launch(
                        arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                    )
                },
                onSave = { saved ->
                    scope.launch(Dispatchers.IO) {
                        var finalEntry = saved
                        if (saved.syncToCalendar && saved.triggerAtMillis != null) {
                            val evId = CalendarSyncManager.syncEntry(ctx, saved)
                            finalEntry = saved.copy(calendarEventId = evId)
                        } else if (!saved.syncToCalendar && saved.calendarEventId != null) {
                            CalendarSyncManager.deleteEvent(ctx, saved.calendarEventId)
                            finalEntry = saved.copy(calendarEventId = null)
                        }
                        dao.upsert(finalEntry)
                        EmailDispatchScheduler.scheduleEntry(ctx, finalEntry)
                        FsNotebookWidget().updateAll(ctx)
                        withContext(Dispatchers.Main) {
                            showComposer = false
                            Toast.makeText(ctx, "Entry saved", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onDelete = { toDelete ->
                    scope.launch(Dispatchers.IO) {
                        EmailDispatchScheduler.cancelEntry(ctx, toDelete.id)
                        CalendarSyncManager.deleteEvent(ctx, toDelete.calendarEventId)
                        dao.deleteById(toDelete.id)
                        FsNotebookWidget().updateAll(ctx)
                        withContext(Dispatchers.Main) {
                            showComposer = false
                            Toast.makeText(ctx, "Entry deleted", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }
    }

    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = ElevatedCard
        ) {
            NotebookSettingsSheet(
                initial = settingsStore.load(),
                onSave = { updated ->
                    settingsStore.save(updated)
                    showSettings = false
                    Toast.makeText(ctx, "Encrypted mail settings saved", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

@Composable
private fun MonthlyDotMatrixCalendar(
    year: Int,
    monthZeroBased: Int,
    selectedDay: Int?,
    entries: List<NotebookEntryEntity>,
    externalEvents: List<ExternalCalendarEvent>,
    hasCalendarPerm: Boolean,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDay: (Int) -> Unit,
    onRequestCalendarPerm: () -> Unit
) {
    val cal = remember(year, monthZeroBased) {
        Calendar.getInstance().apply { set(year, monthZeroBased, 1) }
    }
    val monthTitle = remember(year, monthZeroBased) {
        SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time)
    }
    val firstDayOfWeek = cal.get(Calendar.DAY_OF_WEEK) - 1
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)

    val triggerDays = remember(entries, year, monthZeroBased) {
        entries.mapNotNull { e ->
            val t = e.triggerAtMillis ?: return@mapNotNull null
            val c = Calendar.getInstance().apply { timeInMillis = t }
            if (c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == monthZeroBased) {
                c.get(Calendar.DAY_OF_MONTH)
            } else null
        }.toSet()
    }

    val calendarDays = remember(entries, externalEvents, year, monthZeroBased) {
        val synced = entries.mapNotNull { e ->
            if (!e.syncToCalendar) return@mapNotNull null
            val t = e.triggerAtMillis ?: return@mapNotNull null
            val c = Calendar.getInstance().apply { timeInMillis = t }
            if (c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == monthZeroBased) {
                c.get(Calendar.DAY_OF_MONTH)
            } else null
        }.toSet()
        val ext = externalEvents.mapNotNull { ev ->
            val c = Calendar.getInstance().apply { timeInMillis = ev.startMillis }
            if (c.get(Calendar.YEAR) == year && c.get(Calendar.MONTH) == monthZeroBased) {
                c.get(Calendar.DAY_OF_MONTH)
            } else null
        }.toSet()
        synced + ext
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ElevatedCard)
            .border(1.dp, BorderSubtle, RoundedCornerShape(14.dp))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onPrevMonth, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.ChevronLeft, contentDescription = "Prev", tint = TextPrimary)
            }
            Text(
                text = monthTitle.uppercase(Locale.US),
                color = TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = 4.dp)
            )
            if (!hasCalendarPerm) {
                Text(
                    text = "Sync Cal",
                    color = CalendarCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .border(1.dp, CalendarCyan.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .clickable { onRequestCalendarPerm() }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            IconButton(onClick = onNextMonth, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.ChevronRight, contentDescription = "Next", tint = TextPrimary)
            }
        }

        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach { d ->
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(d, color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        val totalCells = firstDayOfWeek + daysInMonth
        val rows = (totalCells + 6) / 7
        for (r in 0 until rows) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val dayNum = r * 7 + c - firstDayOfWeek + 1
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (dayNum == selectedDay) ArmedOrange.copy(alpha = 0.2f) else Color.Transparent
                            )
                            .clickable(enabled = dayNum in 1..daysInMonth) { onSelectDay(dayNum) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (dayNum in 1..daysInMonth) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = dayNum.toString(),
                                    color = if (dayNum == selectedDay) ArmedOrange else TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = if (dayNum == selectedDay) FontWeight.Bold else FontWeight.Normal
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (dayNum in triggerDays) {
                                        Box(Modifier.size(4.dp).clip(CircleShape).background(ArmedOrange))
                                    }
                                    if (dayNum in calendarDays) {
                                        Box(Modifier.size(4.dp).clip(CircleShape).background(CalendarCyan))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotebookEntryCard(
    entry: NotebookEntryEntity,
    onToggleComplete: () -> Unit,
    onClick: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("MMM d · HH:mm", Locale.US) }
    val borderColor = when {
        entry.isEmailArmed && entry.emailStatus == NotebookEmailStatus.ARMED -> ArmedOrange.copy(alpha = 0.6f)
        entry.syncToCalendar -> CalendarCyan.copy(alpha = 0.45f)
        else -> BorderSubtle
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ElevatedCard)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (entry.isCompleted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = "Complete",
                tint = if (entry.isCompleted) StatusGreen else TextMuted,
                modifier = Modifier.size(20.dp).clickable { onToggleComplete() }
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = entry.title.ifBlank { "(Untitled)" },
                color = if (entry.isCompleted) TextMuted else TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textDecoration = if (entry.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (entry.isPinned) {
                Icon(Icons.Default.PushPin, contentDescription = "Pinned", tint = ArmedOrange, modifier = Modifier.size(14.dp))
            }
        }

        if (entry.body.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = entry.body,
                color = TextMuted,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (entry.triggerAtMillis != null) {
                StatusPill(
                    text = fmt.format(Date(entry.triggerAtMillis)) +
                        if (entry.repeatRule != null && entry.repeatRule != NotebookRepeatRule.NONE) " · ${entry.repeatRule}" else "",
                    color = ArmedOrange
                )
            }
            if (entry.isEmailArmed) {
                val c = when (entry.emailStatus) {
                    NotebookEmailStatus.SENT -> StatusGreen
                    NotebookEmailStatus.FAILED -> StatusRed
                    NotebookEmailStatus.CANCELLED -> TextMuted
                    else -> ArmedOrange
                }
                StatusPill(text = "EMAIL: ${entry.emailStatus}", color = c)
            }
            if (entry.syncToCalendar) {
                StatusPill(text = "CAL SYNC", color = CalendarCyan)
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun UnifiedEntryComposer(
    existing: NotebookEntryEntity?,
    onRequestCalendarPerm: () -> Unit,
    onSave: (NotebookEntryEntity) -> Unit,
    onDelete: (NotebookEntryEntity) -> Unit
) {
    val ctx = LocalContext.current
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var body by remember { mutableStateOf(existing?.body ?: "") }
    var tags by remember { mutableStateOf(existing?.tags ?: "") }
    var isPinned by remember { mutableStateOf(existing?.isPinned ?: false) }

    var reminderEnabled by remember { mutableStateOf(existing?.triggerAtMillis != null) }
    var triggerMillis by remember {
        mutableStateOf(existing?.triggerAtMillis ?: (System.currentTimeMillis() + 30L * 60_000L))
    }
    var repeatRule by remember { mutableStateOf(existing?.repeatRule ?: NotebookRepeatRule.NONE) }

    var emailArmed by remember { mutableStateOf(existing?.isEmailArmed ?: false) }
    var emailTo by remember { mutableStateOf(existing?.emailTo ?: "") }
    var emailCc by remember { mutableStateOf(existing?.emailCc ?: "") }
    var emailSubject by remember { mutableStateOf(existing?.emailSubject ?: "") }
    var emailBody by remember { mutableStateOf(existing?.emailBody ?: "") }

    var syncCalendar by remember { mutableStateOf(existing?.syncToCalendar ?: false) }

    val fmt = remember { SimpleDateFormat("EEE, MMM d yyyy · HH:mm", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = if (existing == null) "NEW FS NOTEBOOK ENTRY" else "EDIT ENTRY",
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (existing != null) {
                IconButton(onClick = { onDelete(existing) }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = StatusRed)
                }
            }
        }

        NotebookField("Title", title) { title = it }
        NotebookField("Body / Notes", body, singleLine = false) { body = it }
        NotebookField("Tags (comma-separated)", tags) { tags = it }

        ToggleRow("Pin to Dashboard & Widget", isPinned, ArmedOrange) { isPinned = it }

        // Reminder Timer
        ToggleRow("Reminder Timer", reminderEnabled, ArmedOrange) { reminderEnabled = it }
        if (reminderEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        val c = Calendar.getInstance().apply { timeInMillis = triggerMillis }
                        DatePickerDialog(
                            ctx,
                            { _, y, m, d ->
                                c.set(y, m, d)
                                triggerMillis = c.timeInMillis
                            },
                            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Date", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        val c = Calendar.getInstance().apply { timeInMillis = triggerMillis }
                        TimePickerDialog(
                            ctx,
                            { _, h, min ->
                                c.set(Calendar.HOUR_OF_DAY, h)
                                c.set(Calendar.MINUTE, min)
                                c.set(Calendar.SECOND, 0)
                                triggerMillis = c.timeInMillis
                            },
                            c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true
                        ).show()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Time", fontSize = 12.sp)
                }
            }
            Text("Scheduled: ${fmt.format(Date(triggerMillis))}", color = ArmedOrange, fontSize = 12.sp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(NotebookRepeatRule.ALL) { rule ->
                    FilterChip(
                        selected = repeatRule == rule,
                        onClick = { repeatRule = rule },
                        label = { Text(rule, fontSize = 10.sp) }
                    )
                }
            }
        }

        // Auto-Send Email
        ToggleRow("Auto-Send Email at Trigger", emailArmed, ArmedOrange) { enabled ->
            emailArmed = enabled
            if (enabled) reminderEnabled = true
        }
        if (emailArmed) {
            if (!EmailDispatchScheduler.canScheduleExactAlarms(ctx)) {
                OutlinedButton(
                    onClick = { ctx.startActivity(EmailDispatchScheduler.exactAlarmSettingsIntent(ctx)) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant Exact Alarm Permission", color = ArmedOrange, fontSize = 12.sp)
                }
            }
            NotebookField("To (recipient email)", emailTo) { emailTo = it }
            NotebookField("CC (optional)", emailCc) { emailCc = it }
            NotebookField("Subject (defaults to title)", emailSubject) { emailSubject = it }
            NotebookField("Email Body (defaults to note body)", emailBody, singleLine = false) { emailBody = it }
        }

        // Google Calendar Sync
        ToggleRow("Google Calendar Sync (FS Notebook)", syncCalendar, CalendarCyan) { enabled ->
            syncCalendar = enabled
            if (enabled) {
                reminderEnabled = true
                if (!CalendarSyncManager.hasPermissions(ctx)) {
                    onRequestCalendarPerm()
                }
            }
        }

        Button(
            onClick = {
                val now = System.currentTimeMillis()
                val entry = NotebookEntryEntity(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                    title = title.trim().ifBlank { "Untitled Note" },
                    body = body.trim(),
                    tags = tags.trim(),
                    isPinned = isPinned,
                    isCompleted = existing?.isCompleted ?: false,
                    triggerAtMillis = if (reminderEnabled) triggerMillis else null,
                    repeatRule = if (reminderEnabled) repeatRule else NotebookRepeatRule.NONE,
                    isEmailArmed = emailArmed,
                    emailTo = if (emailArmed) emailTo.trim() else null,
                    emailCc = if (emailArmed) emailCc.trim().ifBlank { null } else null,
                    emailSubject = if (emailArmed) emailSubject.trim().ifBlank { title.trim() } else null,
                    emailBody = if (emailArmed) emailBody.trim().ifBlank { body.trim() } else null,
                    emailStatus = if (emailArmed) NotebookEmailStatus.ARMED else NotebookEmailStatus.NONE,
                    syncToCalendar = syncCalendar,
                    calendarEventId = existing?.calendarEventId,
                    createdAtMillis = existing?.createdAtMillis ?: now,
                    updatedAtMillis = now
                )
                onSave(entry)
            },
            colors = ButtonDefaults.buttonColors(containerColor = ArmedOrange, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth().height(42.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(if (emailArmed) "Save & Arm Dispatch" else "Save Entry", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun NotebookSettingsSheet(
    initial: NotebookMailSettings,
    onSave: (NotebookMailSettings) -> Unit
) {
    var backend by remember { mutableStateOf(initial.backend) }
    var host by remember { mutableStateOf(initial.smtpHost) }
    var port by remember { mutableStateOf(initial.smtpPort.toString()) }
    var useSsl by remember { mutableStateOf(initial.smtpUseSsl) }
    var user by remember { mutableStateOf(initial.smtpUsername) }
    var pass by remember { mutableStateOf(initial.smtpPassword) }
    var from by remember { mutableStateOf(initial.smtpFrom) }
    var gmailToken by remember { mutableStateOf(initial.gmailOAuthToken) }
    var gmailFrom by remember { mutableStateOf(initial.gmailFrom) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("FS NOTEBOOK MAIL SETTINGS (ENCRYPTED)", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = backend == NotebookMailSettings.BACKEND_SMTP,
                onClick = { backend = NotebookMailSettings.BACKEND_SMTP },
                label = { Text("Custom SMTP") }
            )
            FilterChip(
                selected = backend == NotebookMailSettings.BACKEND_GMAIL_API,
                onClick = { backend = NotebookMailSettings.BACKEND_GMAIL_API },
                label = { Text("Gmail REST API") }
            )
        }

        if (backend == NotebookMailSettings.BACKEND_SMTP) {
            NotebookField("SMTP Host (e.g. smtp.gmail.com)", host) { host = it }
            NotebookField("SMTP Port (587 TLS / 465 SSL)", port) { port = it }
            ToggleRow("Use SSL (Port 465) instead of STARTTLS", useSsl, ArmedOrange) { useSsl = it }
            NotebookField("SMTP Username", user) { user = it }
            NotebookField("SMTP App Password", pass) { pass = it }
            NotebookField("From Email (optional)", from) { from = it }
        } else {
            NotebookField("Gmail OAuth Bearer Token (gmail.send)", gmailToken) { gmailToken = it }
            NotebookField("From Email (optional)", gmailFrom) { gmailFrom = it }
        }

        Button(
            onClick = {
                onSave(
                    NotebookMailSettings(
                        backend = backend,
                        smtpHost = host,
                        smtpPort = port.toIntOrNull() ?: 587,
                        smtpUseSsl = useSsl,
                        smtpUsername = user,
                        smtpPassword = pass,
                        smtpFrom = from,
                        gmailOAuthToken = gmailToken,
                        gmailFrom = gmailFrom
                    )
                )
            },
            colors = ButtonDefaults.buttonColors(containerColor = ArmedOrange, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth().height(42.dp),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text("Save Encrypted Credentials", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, accent: Color, onChecked: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = accent)
        )
    }
}

@Composable
private fun NotebookField(
    label: String,
    value: String,
    singleLine: Boolean = true,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ArmedOrange,
            unfocusedBorderColor = BorderSubtle,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            focusedLabelColor = ArmedOrange,
            unfocusedLabelColor = TextMuted
        ),
        modifier = Modifier.fillMaxWidth()
    )
}
