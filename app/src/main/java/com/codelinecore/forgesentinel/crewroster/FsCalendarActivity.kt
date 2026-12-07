package com.codelinecore.forgesentinel.crewroster

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

class FsCalendarActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WidgetRefreshWorker.schedulePeriodic(this)
        setContent {
            FsCalendarScreen(onBack = { finish() })
        }
    }
}

@Composable
fun FsCalendarScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { CrewRosterDatabase.getInstance(context).crewRosterDao() }
    val telemetryRepo = remember { FlightTelemetryRepository(context) }

    val entries by dao.observeAllEntries().collectAsState(initial = emptyList())
    val configNullable by dao.observeConfig().collectAsState(initial = null)
    val config = configNullable ?: HouseholdConfigEntity()

    var selectedFilter by remember { mutableStateOf("All") }
    var pickedRosterUri by remember { mutableStateOf<Uri?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var pendingParseResult by remember { mutableStateOf<RosterParseResult?>(null) }
    var showPasteDialog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<RosterEntryEntity?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var standbyTarget by remember { mutableStateOf<RosterEntryEntity?>(null) }
    var detailTarget by remember { mutableStateOf<RosterEntryEntity?>(null) }
    var commuteEstimate by remember { mutableStateOf<DohaCommuteEstimate?>(null) }
    var clockTick by remember { mutableStateOf(0) }

    // Tick dual-timezone clock every 30s
    LaunchedEffect(Unit) {
        if (dao.getConfigOnce() == null) {
            dao.upsertConfig(HouseholdConfigEntity())
        }
        while (true) {
            delay(30_000L)
            clockTick++
        }
    }

    val calendarPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants.values.all { it }
        Toast.makeText(
            context,
            if (ok) "Google Calendar permission granted" else "Calendar permission required to sync",
            Toast.LENGTH_SHORT
        ).show()
    }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pickedRosterUri = uri
        }
    }

    val now = System.currentTimeMillis()
    val activeEntry = remember(entries, clockTick) {
        entries.firstOrNull { now in it.startMillis..it.endMillis }
            ?: entries.firstOrNull { it.startMillis >= now }
    }
    val activeLayoverDest = remember(activeEntry) {
        if (activeEntry?.dutyType == DutyType.FLIGHT && !activeEntry.destinationIata.isNullOrBlank()) {
            activeEntry.destinationIata
        } else {
            entries.firstOrNull { it.dutyType == DutyType.FLIGHT && !it.destinationIata.isNullOrBlank() && it.endMillis >= now }
                ?.destinationIata
        }
    }
    val layoverSnapshot = remember(activeLayoverDest, config, clockTick) {
        activeLayoverDest?.let {
            FlightTelemetryRepository.computeLayoverClocks(
                destIata = it,
                baseIata = config.baseIata,
                baseTimeZone = config.baseTimeZone
            )
        }
    }
    val soloParentWindows = remember(entries, config) {
        ChildcareCoverageEngine.computeSoloParentWindows(entries, config)
    }
    val travelWindows = remember(entries, config) {
        TravelWindowDetector.detectWindows(context, entries, config.baseTimeZone)
    }

    val filteredEntries = remember(entries, selectedFilter) {
        when (selectedFilter) {
            "Flights" -> entries.filter { it.dutyType == DutyType.FLIGHT }
            "Standby" -> entries.filter { it.dutyType == DutyType.STANDBY }
            "Leave / Off" -> entries.filter {
                it.dutyType == DutyType.LEAVE || it.dutyType == DutyType.OFF || it.dutyType == DutyType.REST
            }
            "Family" -> entries.filter { it.dutyType == DutyType.FAMILY }
            else -> entries
        }
    }

    Scaffold(
        containerColor = CrewRosterTheme.BgObsidian,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = CrewRosterTheme.SentinelCyan,
                contentColor = CrewRosterTheme.BgObsidian
            ) {
                Text("+ Event", fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = onBack,
                            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("←", color = CrewRosterTheme.TextPrimary, fontSize = 15.sp)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "FS CALENDAR",
                                color = CrewRosterTheme.TextPrimary,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "${config.crewName} • ${config.baseIata} (${config.airlinePrefix})",
                                style = CrewRosterTheme.MonoBadgeStyle,
                                color = CrewRosterTheme.SentinelCyan
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (!CrewCalendarSyncManager.hasCalendarPermissions(context)) {
                                    calendarPermLauncher.launch(
                                        arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
                                    )
                                } else {
                                    scope.launch {
                                        val cals = withContext(Dispatchers.IO) {
                                            CrewCalendarSyncManager.listWritableCalendars(context)
                                        }
                                        val targetId = if (config.targetCalendarId > 0L) config.targetCalendarId
                                        else cals.firstOrNull()?.id ?: -1L
                                        if (targetId <= 0L) {
                                            Toast.makeText(context, "No writable Google Calendar found", Toast.LENGTH_SHORT).show()
                                        } else {
                                            val syncedMap = withContext(Dispatchers.IO) {
                                                CrewCalendarSyncManager.syncEntries(
                                                    context = context,
                                                    entries = entries,
                                                    targetCalendarId = targetId,
                                                    includeEmojis = config.includeEmojisInCalendar
                                                )
                                            }
                                            entries.forEach { e ->
                                                syncedMap[e.id]?.let { evId ->
                                                    dao.upsertEntry(e.copy(calendarEventId = evId, syncedCalendarId = targetId))
                                                }
                                            }
                                            WidgetRefreshWorker.triggerImmediate(context)
                                            Toast.makeText(context, "Synced ${syncedMap.size} events to Google Calendar", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                            border = BorderStroke(1.dp, CrewRosterTheme.EmeraldPulse),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("Sync", color = CrewRosterTheme.EmeraldPulse, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { showSettings = true },
                            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("⚙", color = CrewRosterTheme.TextPrimary, fontSize = 14.sp)
                        }
                    }
                }
            }

            // Live Status HUD + Doha Commute Quick Action
            item {
                val (badge, statusText) = CalendarEmojiMapper.liveStatusBadge(activeEntry)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CrewRosterTheme.CardSurface,
                    border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(badge, fontSize = 20.sp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "LIVE STATUS HUD",
                                        style = CrewRosterTheme.MonoBadgeStyle,
                                        color = CrewRosterTheme.TextSecondary
                                    )
                                    Text(
                                        text = statusText,
                                        color = CrewRosterTheme.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val targetTime = activeEntry?.endMillis ?: (System.currentTimeMillis() + 3_600_000L)
                                        val est = DohaCommuteTracker.estimateDriveToDoh(
                                            originLabel = config.homeOriginLabel,
                                            targetArrivalMillis = targetTime,
                                            googleRoutesApiKey = config.googleRoutesApiKey,
                                            baseTimeZone = config.baseTimeZone
                                        )
                                        commuteEstimate = est
                                        DohaCommuteTracker.postLeaveForDohNotification(
                                            context,
                                            est,
                                            activeEntry?.flightNumber ?: "DOH Pickup"
                                        )
                                    }
                                },
                                border = BorderStroke(1.dp, CrewRosterTheme.ForgeAmber),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("🚗 DOH", color = CrewRosterTheme.ForgeAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        commuteEstimate?.let { est ->
                            Text(
                                text = "🚗 ${est.originLabel} → ${est.destinationLabel}: ${est.driveMinutes}m drive (+${est.bufferMinutes}m buffer) • Leave by ${est.leaveByTimeFormatted}",
                                style = CrewRosterTheme.MonoBadgeStyle,
                                color = CrewRosterTheme.ForgeAmber
                            )
                        }
                    }
                }
            }

            // Module 3: Dual-Timezone Layover Clock HUD
            if (layoverSnapshot != null) {
                item {
                    LayoverHudCard(snapshot = layoverSnapshot)
                }
            }

            // Module 5: Family Travel Window Detector Banner
            if (travelWindows.isNotEmpty()) {
                item {
                    val topWindow = travelWindows.first()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CrewRosterTheme.SentinelCyan.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, CrewRosterTheme.SentinelCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(topWindow.badge, fontSize = 22.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "FAMILY TRAVEL WINDOW DETECTED",
                                    style = CrewRosterTheme.MonoBadgeStyle,
                                    color = CrewRosterTheme.SentinelCyan
                                )
                                Text(
                                    text = topWindow.dateRangeLabel,
                                    color = CrewRosterTheme.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = topWindow.sourceSummary,
                                    color = CrewRosterTheme.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            // Module 4: Solo-Parent Coverage Overlay
            if (soloParentWindows.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CrewRosterTheme.ForgeAmber.copy(alpha = 0.10f),
                        border = BorderStroke(1.dp, CrewRosterTheme.ForgeAmber.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "🟡👨‍👧 SOLO PARENT WINDOWS (${soloParentWindows.size})",
                                style = CrewRosterTheme.MonoBadgeStyle,
                                color = CrewRosterTheme.ForgeAmber
                            )
                            soloParentWindows.take(3).forEach { w ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${w.dateFormatted} • ${w.flightNumber ?: w.flightTitle}",
                                        color = CrewRosterTheme.TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = w.uncoveredWindowLabel,
                                        color = CrewRosterTheme.ForgeAmber,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Module 1: Multimodal Roster Scanner Card
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CrewRosterTheme.CardSurface,
                    border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "MONTHLY ROSTER SCANNER (ML KIT OCR)",
                            style = CrewRosterTheme.MonoBadgeStyle,
                            color = CrewRosterTheme.TextSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    galleryPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                border = BorderStroke(1.dp, CrewRosterTheme.SentinelCyan),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Pick Roster Image", color = CrewRosterTheme.SentinelCyan, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { showPasteDialog = true },
                                border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Paste Roster Text", color = CrewRosterTheme.TextPrimary, fontSize = 12.sp)
                            }
                        }

                        if (pickedRosterUri != null) {
                            Text(
                                text = "Selected: ${pickedRosterUri?.lastPathSegment ?: "Roster Image"}",
                                color = CrewRosterTheme.EmeraldPulse,
                                fontSize = 11.sp
                            )
                            Button(
                                onClick = {
                                    val uri = pickedRosterUri ?: return@Button
                                    isScanning = true
                                    scope.launch {
                                        val res = RosterVisionParser.parseFromImageUri(context, uri, config)
                                        isScanning = false
                                        if (res.entries.isEmpty()) {
                                            Toast.makeText(
                                                context,
                                                "No duty spans detected in image. Try Paste Roster Text.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        } else {
                                            pendingParseResult = res
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.ForgeAmber),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Scan & Parse Roster", color = CrewRosterTheme.BgObsidian, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (isScanning) {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = CrewRosterTheme.ForgeAmber,
                                trackColor = CrewRosterTheme.BgObsidian
                            )
                        }
                    }
                }
            }

            // Filter Chips
            item {
                val filters = listOf("All", "Flights", "Standby", "Leave / Off", "Family")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filters.forEach { f ->
                        val active = selectedFilter == f
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (active) CrewRosterTheme.SentinelCyan.copy(alpha = 0.2f) else CrewRosterTheme.CardSurface,
                            border = BorderStroke(
                                1.dp,
                                if (active) CrewRosterTheme.SentinelCyan else CrewRosterTheme.CardBorder
                            ),
                            modifier = Modifier.clickable { selectedFilter = f }
                        ) {
                            Text(
                                text = f,
                                color = if (active) CrewRosterTheme.SentinelCyan else CrewRosterTheme.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            // Roster Entries List
            if (filteredEntries.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = CrewRosterTheme.CardSurface,
                        border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("✈️🇶🇦", fontSize = 28.sp)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "No FS CALENDAR entries yet",
                                color = CrewRosterTheme.TextPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Pick a monthly roster screenshot, paste roster text, or tap + Event.",
                                color = CrewRosterTheme.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            } else {
                items(filteredEntries, key = { it.id }) { entry ->
                    RosterEntryCard(
                        entry = entry,
                        baseTimeZone = config.baseTimeZone,
                        onStandbyActivate = { standbyTarget = entry },
                        onRefreshTelemetry = {
                            scope.launch {
                                val res = telemetryRepo.enrichFlight(entry)
                                WidgetRefreshWorker.triggerImmediate(context)
                                Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onOpenVaultChecklist = { detailTarget = entry },
                        onEdit = { editingEntry = entry },
                        onDelete = {
                            scope.launch {
                                dao.deleteEntry(entry.id)
                                WidgetRefreshWorker.triggerImmediate(context)
                            }
                        }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(64.dp)) }
        }
    }

    // Paste Roster Text fallback dialog
    if (showPasteDialog) {
        var pasted by remember {
            mutableStateOf(
                "DEC 2026 LOCAL\n02 JED 1182C\n05 KUL 848\n10 WASHINGTON 707\n14 PSBY\n18 LVE\n22 OFF"
            )
        }
        Dialog(onDismissRequest = { showPasteDialog = false }) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = CrewRosterTheme.CardSurface,
                border = BorderStroke(1.dp, CrewRosterTheme.CardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "PASTE MONTHLY ROSTER TEXT",
                        style = CrewRosterTheme.MonoBadgeStyle,
                        color = CrewRosterTheme.SentinelCyan
                    )
                    OutlinedTextField(
                        value = pasted,
                        onValueChange = { pasted = it },
                        minLines = 6,
                        maxLines = 10,
                        colors = fsFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showPasteDialog = false }) {
                            Text("Cancel", color = CrewRosterTheme.TextSecondary)
                        }
                        Button(
                            onClick = {
                                showPasteDialog = false
                                val res = RosterVisionParser.parseFromText(pasted, config)
                                pendingParseResult = res
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.SentinelCyan)
                        ) {
                            Text("Parse Roster", color = CrewRosterTheme.BgObsidian, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // Review & Sync Bottom Sheet Dialog
    pendingParseResult?.let { parseRes ->
        val calendars = remember { CrewCalendarSyncManager.listWritableCalendars(context) }
        RosterReviewDialog(
            parseResult = parseRes,
            calendars = calendars,
            selectedCalendarId = config.targetCalendarId,
            onDismiss = { pendingParseResult = null },
            onConfirmSaveAndSync = { reviewedEntries, targetCalId, syncNow ->
                pendingParseResult = null
                scope.launch {
                    dao.upsertEntries(reviewedEntries)
                    if (targetCalId > 0L) {
                        val calName = calendars.firstOrNull { it.id == targetCalId }?.displayName ?: config.targetCalendarName
                        dao.upsertConfig(config.copy(targetCalendarId = targetCalId, targetCalendarName = calName))
                    }
                    reviewedEntries.filter { it.dutyType == DutyType.FLIGHT }.forEach { flight ->
                        ArrivalAlertWorker.scheduleForEntry(context, flight)
                        PreFlightChecklistWorker.schedule24hBefore(context, flight)
                    }
                    if (syncNow && targetCalId > 0L && CrewCalendarSyncManager.hasCalendarPermissions(context)) {
                        val syncedMap = withContext(Dispatchers.IO) {
                            CrewCalendarSyncManager.syncEntries(
                                context = context,
                                entries = reviewedEntries,
                                targetCalendarId = targetCalId,
                                includeEmojis = config.includeEmojisInCalendar
                            )
                        }
                        reviewedEntries.forEach { e ->
                            syncedMap[e.id]?.let { evId ->
                                dao.upsertEntry(e.copy(calendarEventId = evId, syncedCalendarId = targetCalId))
                            }
                        }
                        Toast.makeText(context, "Saved & synced ${syncedMap.size} events to Google Calendar", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Saved ${reviewedEntries.size} entries to FS CALENDAR", Toast.LENGTH_SHORT).show()
                    }
                    WidgetRefreshWorker.triggerImmediate(context)
                }
            }
        )
    }

    // Standby Activation Sheet
    standbyTarget?.let { psby ->
        StandbyActivationDialog(
            standbyEntry = psby,
            airlinePrefix = config.airlinePrefix,
            onDismiss = { standbyTarget = null },
            onActivate = { flightNum, destIata, tripDays ->
                standbyTarget = null
                scope.launch {
                    val meta = CalendarEmojiMapper.resolveAirport(destIata)
                    val converted = psby.copy(
                        dutyType = DutyType.FLIGHT,
                        flightNumber = flightNum,
                        destinationIata = destIata,
                        destinationCity = meta?.city ?: destIata,
                        title = "${psby.crewLabel} Flight: ${meta?.city ?: destIata} ($destIata) - $flightNum",
                        emojiPrefix = CalendarEmojiMapper.prefixForDuty(DutyType.FLIGHT, destIata),
                        endMillis = psby.startMillis + tripDays * 86_400_000L,
                        statusLabel = "ACTIVE",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    dao.upsertEntry(converted)
                    val enriched = telemetryRepo.enrichFlight(converted).updatedEntry
                    ArrivalAlertWorker.scheduleForEntry(context, enriched)
                    PreFlightChecklistWorker.schedule24hBefore(context, enriched)

                    if (config.targetCalendarId > 0L && CrewCalendarSyncManager.hasCalendarPermissions(context)) {
                        val evId = withContext(Dispatchers.IO) {
                            CrewCalendarSyncManager.upsertSingleEvent(
                                context,
                                enriched,
                                config.targetCalendarId,
                                config.includeEmojisInCalendar
                            )
                        }
                        if (evId != null) {
                            dao.upsertEntry(enriched.copy(calendarEventId = evId, syncedCalendarId = config.targetCalendarId))
                        }
                    }
                    WidgetRefreshWorker.triggerImmediate(context)
                    Toast.makeText(context, "Standby converted to $flightNum ($destIata)", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Create / Edit Event Dialog
    if (showCreateDialog || editingEntry != null) {
        EventEditDialog(
            initialEntry = editingEntry,
            config = config,
            onDismiss = {
                showCreateDialog = false
                editingEntry = null
            },
            onSave = { saved ->
                showCreateDialog = false
                editingEntry = null
                scope.launch {
                    dao.upsertEntry(saved)
                    if (saved.dutyType == DutyType.FLIGHT) {
                        ArrivalAlertWorker.scheduleForEntry(context, saved)
                        PreFlightChecklistWorker.schedule24hBefore(context, saved)
                    }
                    WidgetRefreshWorker.triggerImmediate(context)
                }
            }
        )
    }

    // Vault & Checklist Sheet
    detailTarget?.let { entry ->
        EventDetailSheetDialog(entry = entry, onDismiss = { detailTarget = null })
    }

    // Settings Dialog
    if (showSettings) {
        FsCalendarSettingsDialog(
            config = config,
            onDismiss = { showSettings = false },
            onSave = { updated ->
                showSettings = false
                scope.launch {
                    dao.upsertConfig(updated)
                    WidgetRefreshWorker.triggerImmediate(context)
                    Toast.makeText(context, "FS CALENDAR settings saved", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

@Composable
fun LayoverHudCard(snapshot: LayoverClockSnapshot) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CrewRosterTheme.CardSurface,
        border = BorderStroke(1.dp, CrewRosterTheme.SentinelCyan.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DUAL-TIMEZONE LAYOVER CLOCK",
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.SentinelCyan
                )
                Text(
                    text = snapshot.hourDiffLabel,
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.TextSecondary
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CrewRosterTheme.BgObsidian)
                        .padding(10.dp)
                ) {
                    Text("🇶🇦 ${snapshot.baseIata} (DOHA)", style = CrewRosterTheme.MonoBadgeStyle, color = CrewRosterTheme.TextSecondary)
                    Text(snapshot.baseTimeFormatted, style = CrewRosterTheme.MonoClockStyle, color = CrewRosterTheme.TextPrimary)
                    Text(snapshot.baseDateFormatted, color = CrewRosterTheme.TextSecondary, fontSize = 11.sp)
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CrewRosterTheme.BgObsidian)
                        .padding(10.dp)
                ) {
                    Text("${snapshot.destFlag} ${snapshot.destIata} (${snapshot.destCity.uppercase(Locale.US)})", style = CrewRosterTheme.MonoBadgeStyle, color = CrewRosterTheme.SentinelCyan)
                    Text(snapshot.destTimeFormatted, style = CrewRosterTheme.MonoClockStyle, color = CrewRosterTheme.SentinelCyan)
                    Text(snapshot.destDateFormatted, color = CrewRosterTheme.TextSecondary, fontSize = 11.sp)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (snapshot.isGoodTimeToCallNow) CrewRosterTheme.EmeraldPulse.copy(alpha = 0.14f)
                        else CrewRosterTheme.BgObsidian
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (snapshot.isGoodTimeToCallNow) "🟢 Best Window to Call (Open Now)" else "Best Window to Call",
                    color = if (snapshot.isGoodTimeToCallNow) CrewRosterTheme.EmeraldPulse else CrewRosterTheme.TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = snapshot.bestCallWindowLabel,
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.TextPrimary
                )
            }
        }
    }
}

@Composable
fun RosterEntryCard(
    entry: RosterEntryEntity,
    baseTimeZone: String,
    onStandbyActivate: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onOpenVaultChecklist: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = when {
        abs(entry.delayMinutes) > 15 -> CrewRosterTheme.CrimsonSignal
        entry.dutyType == DutyType.FLIGHT -> CrewRosterTheme.SentinelCyan
        entry.dutyType == DutyType.STANDBY -> CrewRosterTheme.ForgeAmber
        entry.dutyType == DutyType.LEAVE -> CrewRosterTheme.EmeraldPulse
        else -> CrewRosterTheme.SlateMuted
    }
    val dateFmt = remember(baseTimeZone) {
        SimpleDateFormat("EEE dd MMM", Locale.US).apply { timeZone = TimeZone.getTimeZone(baseTimeZone) }
    }
    val timeFmt = remember(baseTimeZone) {
        SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone(baseTimeZone) }
    }
    val rangeLabel = if (entry.isAllDay) {
        "${dateFmt.format(Date(entry.startMillis))} – ${dateFmt.format(Date((entry.endMillis - 1L).coerceAtLeast(entry.startMillis)))}"
    } else {
        "${dateFmt.format(Date(entry.startMillis))} ${timeFmt.format(Date(entry.startMillis))} → ${timeFmt.format(Date(entry.endMillis))}"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CrewRosterTheme.CardSurface,
        border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EmojiBadgeBox(emoji = entry.emojiPrefix)
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = entry.dutyType,
                            style = CrewRosterTheme.MonoBadgeStyle,
                            color = accent
                        )
                        if (!entry.flightNumber.isNullOrBlank()) {
                            Text(
                                text = entry.flightNumber,
                                style = CrewRosterTheme.MonoBadgeStyle,
                                color = CrewRosterTheme.TextPrimary
                            )
                        }
                        if (!entry.destinationIata.isNullOrBlank()) {
                            Text(
                                text = "${entry.originIata}→${entry.destinationIata}",
                                style = CrewRosterTheme.MonoBadgeStyle,
                                color = CrewRosterTheme.SentinelCyan
                            )
                        }
                        if (entry.calendarEventId != null) {
                            Text("🟢", fontSize = 10.sp)
                        }
                    }
                    Text(
                        text = entry.title,
                        color = CrewRosterTheme.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = rangeLabel,
                        color = CrewRosterTheme.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            // Telemetry details if populated
            val telemetryParts = listOfNotNull(
                entry.terminal?.let { "T$it" },
                entry.gate?.let { "Gate $it" },
                entry.aircraftType,
                if (entry.delayMinutes > 15) "DELAY +${entry.delayMinutes}m" else if (entry.delayMinutes < -15) "EARLY ${entry.delayMinutes}m" else null
            )
            if (telemetryParts.isNotEmpty()) {
                Text(
                    text = telemetryParts.joinToString(" • "),
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = if (entry.delayMinutes > 15) CrewRosterTheme.CrimsonSignal else CrewRosterTheme.EmeraldPulse
                )
            }

            HorizontalDivider(color = CrewRosterTheme.CardBorder)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (entry.dutyType == DutyType.STANDBY) {
                    Button(
                        onClick = onStandbyActivate,
                        colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.ForgeAmber),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("Standby Activated", color = CrewRosterTheme.BgObsidian, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (entry.dutyType == DutyType.FLIGHT) {
                    OutlinedButton(
                        onClick = onRefreshTelemetry,
                        border = BorderStroke(1.dp, CrewRosterTheme.SentinelCyan),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text("Telemetry", color = CrewRosterTheme.SentinelCyan, fontSize = 11.sp)
                    }
                }
                OutlinedButton(
                    onClick = onOpenVaultChecklist,
                    border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Vault & Checklist", color = CrewRosterTheme.TextPrimary, fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onEdit,
                    border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Edit / Emoji", color = CrewRosterTheme.TextSecondary, fontSize = 11.sp)
                }
                TextButton(
                    onClick = onDelete,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("Delete", color = CrewRosterTheme.CrimsonSignal, fontSize = 11.sp)
                }
            }
        }
    }
}
