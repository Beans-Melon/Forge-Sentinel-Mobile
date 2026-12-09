package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.codelinecore.forgesentinel.fscalendar.data.sync.CalendarContractSyncEngine
import com.codelinecore.forgesentinel.fscalendar.data.sync.EventAttachmentVault
import com.codelinecore.forgesentinel.fscalendar.data.sync.FlightTelemetryRepository
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarEmojiMapper
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarIntelligence
import com.codelinecore.forgesentinel.fscalendar.domain.parser.SmartImageEventParser
import com.codelinecore.forgesentinel.fscalendar.domain.parser.SmartImportResult
import com.codelinecore.forgesentinel.fscalendar.widget.FsCalendarSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class CalendarViewMode(val label: String) {
    MONTH("Month"),
    WEEK("Week"),
    DAY("Day"),
    AGENDA("Agenda")
}

class FsCalendarActivity : ComponentActivity() {

    companion object {
        const val EXTRA_OPEN_DATE = "fs_cal_open_date"
        const val EXTRA_QUICK_ADD = "fs_cal_quick_add"
    }

    private var incomingShareUri by mutableStateOf<Uri?>(null)
    private var incomingOpenDate by mutableStateOf<LocalDate?>(null)
    private var incomingQuickAdd by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FsCalendarSyncWorker.schedulePeriodic(this)
        handleIncomingIntent(intent)
        setContent {
            FsCalendarScreen(
                incomingShareUri = incomingShareUri,
                onConsumeShareUri = { incomingShareUri = null },
                incomingOpenDate = incomingOpenDate,
                onConsumeOpenDate = { incomingOpenDate = null },
                incomingQuickAdd = incomingQuickAdd,
                onConsumeQuickAdd = { incomingQuickAdd = false },
                onBack = { finish() }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                incomingShareUri = uri
            }
        }
        if (intent.hasExtra(EXTRA_OPEN_DATE)) {
            val epochDay = intent.getLongExtra(EXTRA_OPEN_DATE, Long.MIN_VALUE)
            if (epochDay != Long.MIN_VALUE) {
                incomingOpenDate = LocalDate.ofEpochDay(epochDay)
            }
        }
        if (intent.getBooleanExtra(EXTRA_QUICK_ADD, false)) {
            incomingQuickAdd = true
        }
    }
}

@Composable
fun FsCalendarScreen(
    incomingShareUri: Uri?,
    onConsumeShareUri: () -> Unit,
    incomingOpenDate: LocalDate? = null,
    onConsumeOpenDate: () -> Unit = {},
    incomingQuickAdd: Boolean = false,
    onConsumeQuickAdd: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { FsCalendarDatabase.getInstance(context).dao() }
    val telemetryRepo = remember { FlightTelemetryRepository(context) }
    val vault = remember { EventAttachmentVault(context) }

    val allEvents by dao.observeAllEvents().collectAsState(initial = emptyList())
    val settingsOrNull by dao.observeSettings().collectAsState(initial = null)
    val settings = settingsOrNull ?: CalendarSettingsEntity()
    val zone = remember(settings.baseTimeZone) {
        runCatching { ZoneId.of(settings.baseTimeZone) }.getOrDefault(ZoneId.of("Asia/Qatar"))
    }

    var viewMode by remember { mutableStateOf(CalendarViewMode.MONTH) }
    var selectedDate by remember { mutableStateOf(LocalDate.now(zone)) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var activeLayerFilter by remember { mutableStateOf("All") }
    var showFabMenu by remember { mutableStateOf(false) }
    var isScanningImage by remember { mutableStateOf(false) }

    var pendingImport by remember { mutableStateOf<SmartImportResult?>(null) }
    var showPasteTextDialog by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<FsEventEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var editorDefaultHour by remember { mutableStateOf<Int?>(null) }
    var detailEvent by remember { mutableStateOf<FsEventEntity?>(null) }
    var clockTick by remember { mutableStateOf(0) }

    LaunchedEffect(Unit) {
        if (dao.getSettingsOnce() == null) dao.upsertSettings(CalendarSettingsEntity())
        while (true) {
            delay(30_000L)
            clockTick++
        }
    }

    // Handle deep-link from Home Screen Widget (day tap or "+" quick-add pill)
    LaunchedEffect(incomingOpenDate) {
        val d = incomingOpenDate ?: return@LaunchedEffect
        onConsumeOpenDate()
        selectedDate = d
    }

    LaunchedEffect(incomingQuickAdd) {
        if (!incomingQuickAdd) return@LaunchedEffect
        onConsumeQuickAdd()
        editingEvent = null
        editorDefaultHour = null
        showEditor = true
    }

    // Automatically parse incoming Android Share-Sheet (ACTION_SEND) screenshot!
    LaunchedEffect(incomingShareUri) {
        val uri = incomingShareUri ?: return@LaunchedEffect
        onConsumeShareUri()
        isScanningImage = true
        val parsed = SmartImageEventParser.parseImageUri(context, uri, settings)
        isScanningImage = false
        pendingImport = parsed
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants.values.all { it }
        Toast.makeText(context, if (ok) "Google Calendar connected" else "Calendar permission required", Toast.LENGTH_SHORT).show()
    }

    val screenshotPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isScanningImage = true
            scope.launch {
                val res = SmartImageEventParser.parseImageUri(context, uri, settings)
                isScanningImage = false
                pendingImport = res
            }
        }
    }

    val filteredEvents = remember(allEvents, searchQuery, activeLayerFilter) {
        allEvents.filter { ev ->
            val matchQuery = searchQuery.isBlank() ||
                ev.title.contains(searchQuery, ignoreCase = true) ||
                ev.location.contains(searchQuery, ignoreCase = true) ||
                ev.description.contains(searchQuery, ignoreCase = true)
            val matchLayer = when (activeLayerFilter) {
                "Flights" -> ev.category == EventCategory.FLIGHT || ev.category == EventCategory.STANDBY
                "Work / BIM" -> ev.category == EventCategory.WORK_BIM || ev.category == EventCategory.URGENT
                "Family" -> ev.category == EventCategory.FAMILY || ev.category == EventCategory.BIRTHDAY
                "Personal" -> ev.category == EventCategory.PERSONAL
                "Leave / Off" -> ev.category == EventCategory.LEAVE || ev.category == EventCategory.OFF_REST
                else -> true
            }
            matchQuery && matchLayer
        }
    }

    val nowMs = System.currentTimeMillis()
    val activeFlightDest = remember(allEvents, clockTick) {
        allEvents.firstOrNull {
            it.category == EventCategory.FLIGHT && !it.destinationIata.isNullOrBlank() && it.endMillis >= nowMs
        }?.destinationIata
    }
    val layoverSnapshot = remember(activeFlightDest, settings, clockTick) {
        activeFlightDest?.let {
            FlightTelemetryRepository.computeLayoverClocks(it, settings.baseIata, settings.baseTimeZone)
        }
    }
    val soloParentAlerts = remember(allEvents, settings) {
        CalendarIntelligence.computeSoloParentAlerts(allEvents, settings)
    }
    val mutualFreeWindows = remember(allEvents, settings) {
        CalendarIntelligence.detectMutualFreeWindows(allEvents, settings.baseTimeZone)
    }

    Scaffold(
        containerColor = FsCalendarTheme.BgObsidian,
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(visible = showFabMenu) {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            onClick = {
                                showFabMenu = false
                                screenshotPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.ForgeAmber)
                        ) {
                            Text("📷 Smart Scan / Import Screenshot", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                showFabMenu = false
                                showPasteTextDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.CardSurface),
                            border = BorderStroke(1.dp, FsCalendarTheme.GridBorder)
                        ) {
                            Text("📋 Paste Roster / Booking Text", color = FsCalendarTheme.TextPrimary, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                showFabMenu = false
                                editingEvent = null
                                editorDefaultHour = null
                                showEditor = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.SentinelCyan)
                        ) {
                            Text("⚡ New Event / Quick-Add", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
                FloatingActionButton(
                    onClick = { showFabMenu = !showFabMenu },
                    containerColor = FsCalendarTheme.SentinelCyan,
                    contentColor = FsCalendarTheme.BgObsidian
                ) {
                    Text(if (showFabMenu) "×" else "+", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Top Bar: Brand + Today + Search + Two-Way Sync + Settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FsCalendarTheme.CardSurface)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = onBack,
                        border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("←", color = FsCalendarTheme.TextPrimary, fontSize = 14.sp) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "FS CALENDAR",
                        color = FsCalendarTheme.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { selectedDate = LocalDate.now(zone) },
                        border = BorderStroke(1.dp, FsCalendarTheme.SentinelCyan),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("Today", color = FsCalendarTheme.SentinelCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = { showSearch = !showSearch },
                        border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("🔍", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = {
                            if (!CalendarContractSyncEngine.hasPermissions(context)) {
                                permLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                            } else {
                                scope.launch {
                                    val cals = withContext(Dispatchers.IO) { CalendarContractSyncEngine.listWritableCalendars(context) }
                                    val targetId = if (settings.defaultTargetCalendarId > 0L) settings.defaultTargetCalendarId else (cals.firstOrNull()?.id ?: -1L)
                                    val startRange = System.currentTimeMillis() - 30L * 86_400_000L
                                    val endRange = System.currentTimeMillis() + 180L * 86_400_000L
                                    val pulled = CalendarContractSyncEngine.pullFromDeviceCalendars(context, dao, startRange, endRange)
                                    val pushed = if (targetId > 0L) {
                                        val map = CalendarContractSyncEngine.pushEvents(context, allEvents, targetId, settings.includeEmojisInGoogleCalendar)
                                        allEvents.forEach { e ->
                                            map[e.id]?.let { evId -> dao.upsertEvent(e.copy(calendarEventId = evId, calendarId = targetId)) }
                                        }
                                        map.size
                                    } else 0
                                    FsCalendarSyncWorker.triggerImmediate(context)
                                    Toast.makeText(context, "Two-way sync: $pulled pulled, $pushed pushed", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        border = BorderStroke(1.dp, FsCalendarTheme.EmeraldPulse),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("Sync", color = FsCalendarTheme.EmeraldPulse, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                    OutlinedButton(
                        onClick = { showSettings = true },
                        border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) { Text("⚙", color = FsCalendarTheme.TextPrimary, fontSize = 13.sp) }
                }
            }

            // View Switcher Pill (Month | Week | Day | Agenda)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FsCalendarTheme.CardSurface)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CalendarViewMode.entries.forEach { mode ->
                    val active = mode == viewMode
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) FsCalendarTheme.SentinelCyan.copy(alpha = 0.22f) else FsCalendarTheme.BgObsidian,
                        border = BorderStroke(1.dp, if (active) FsCalendarTheme.SentinelCyan else FsCalendarTheme.GridBorder),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { viewMode = mode }
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                text = mode.label,
                                color = if (active) FsCalendarTheme.SentinelCyan else FsCalendarTheme.TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Multi-Calendar Layer Filter Rail
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(FsCalendarTheme.BgObsidian)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("All", "Flights", "Work / BIM", "Family", "Personal", "Leave / Off").forEach { layer ->
                    val sel = activeLayerFilter == layer
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (sel) FsCalendarTheme.SentinelCyan.copy(alpha = 0.18f) else FsCalendarTheme.CardSurface,
                        border = BorderStroke(1.dp, if (sel) FsCalendarTheme.SentinelCyan else FsCalendarTheme.GridBorder),
                        modifier = Modifier.clickable { activeLayerFilter = layer }
                    ) {
                        Text(
                            text = layer,
                            color = if (sel) FsCalendarTheme.SentinelCyan else FsCalendarTheme.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search events, locations, flights…") },
                    singleLine = true,
                    colors = fsCalFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }

            if (isScanningImage) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = FsCalendarTheme.ForgeAmber,
                    trackColor = FsCalendarTheme.CardSurface
                )
            }

            // Active View Surface
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (viewMode) {
                    CalendarViewMode.MONTH -> MonthGridView(
                        selectedDate = selectedDate,
                        events = filteredEvents,
                        zone = zone,
                        onSelectDate = { selectedDate = it },
                        onEventClick = { detailEvent = it },
                        onQuickAddForDate = { d ->
                            selectedDate = d
                            editingEvent = null
                            editorDefaultHour = null
                            showEditor = true
                        }
                    )
                    CalendarViewMode.WEEK -> WeekTimelineView(
                        selectedDate = selectedDate,
                        events = filteredEvents,
                        zone = zone,
                        onSelectDate = { selectedDate = it },
                        onEventClick = { detailEvent = it },
                        onQuickCreateAtSlot = { d, hr ->
                            selectedDate = d
                            editingEvent = null
                            editorDefaultHour = hr
                            showEditor = true
                        }
                    )
                    CalendarViewMode.DAY -> DayScheduleView(
                        selectedDate = selectedDate,
                        events = filteredEvents,
                        zone = zone,
                        layoverSnapshot = layoverSnapshot,
                        onEventClick = { detailEvent = it },
                        onQuickCreateAtHour = { d, hr ->
                            selectedDate = d
                            editingEvent = null
                            editorDefaultHour = hr
                            showEditor = true
                        }
                    )
                    CalendarViewMode.AGENDA -> AgendaView(
                        events = filteredEvents,
                        zone = zone,
                        layoverSnapshot = layoverSnapshot,
                        soloParentAlerts = soloParentAlerts,
                        mutualFreeWindows = mutualFreeWindows,
                        onEventClick = { detailEvent = it }
                    )
                }
            }
        }
    }

    // Event Editor Sheet (with Natural Language Quick-Add)
    if (showEditor) {
        val cals = remember { CalendarContractSyncEngine.listWritableCalendars(context) }
        EventEditorSheet(
            initialEvent = editingEvent,
            defaultDate = selectedDate,
            defaultHour = editorDefaultHour,
            zone = zone,
            settings = settings,
            calendars = cals,
            onDismiss = { showEditor = false; editingEvent = null },
            onSave = { saved ->
                showEditor = false
                editingEvent = null
                scope.launch {
                    dao.upsertEvent(saved)
                    val targetCal = saved.calendarId ?: settings.defaultTargetCalendarId
                    if (targetCal > 0L && CalendarContractSyncEngine.hasPermissions(context)) {
                        val evId = withContext(Dispatchers.IO) {
                            CalendarContractSyncEngine.upsertSingleEvent(context, saved, targetCal, settings.includeEmojisInGoogleCalendar)
                        }
                        if (evId != null) dao.upsertEvent(saved.copy(calendarEventId = evId, calendarId = targetCal))
                    }
                    FsCalendarSyncWorker.triggerImmediate(context)
                }
            }
        )
    }

    // Event Detail + Pass Vault + Checklist + Standby Activation
    detailEvent?.let { ev ->
        EventDetailDialog(
            event = ev,
            zone = zone,
            airlinePrefix = settings.airlinePrefix,
            onDismiss = { detailEvent = null },
            onEdit = {
                detailEvent = null
                editingEvent = ev
                showEditor = true
            },
            onDelete = {
                detailEvent = null
                scope.launch {
                    ev.calendarEventId?.let { CalendarContractSyncEngine.deleteCalendarEvent(context, it) }
                    dao.deleteEvent(ev.id)
                    FsCalendarSyncWorker.triggerImmediate(context)
                }
            },
            onRefreshTelemetry = {
                scope.launch {
                    val res = telemetryRepo.enrichFlight(ev)
                    detailEvent = res.event
                    FsCalendarSyncWorker.triggerImmediate(context)
                    Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                }
            },
            onStandbyConvert = { flt, dest, days ->
                detailEvent = null
                scope.launch {
                    val meta = CalendarEmojiMapper.resolveAirport(dest)
                    val converted = ev.copy(
                        category = EventCategory.FLIGHT,
                        flightNumber = flt,
                        destinationIata = dest,
                        destinationCity = meta?.city ?: dest,
                        title = "${settings.personLabel} Flight: ${meta?.city ?: dest} ($dest) - $flt",
                        location = "${settings.baseIata} → $dest",
                        emojiPrefix = CalendarEmojiMapper.defaultEmojiForCategory(EventCategory.FLIGHT, dest),
                        endMillis = ev.startMillis + days * 86_400_000L,
                        statusLabel = "ACTIVE",
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    dao.upsertEvent(converted)
                    val enriched = telemetryRepo.enrichFlight(converted).event
                    val targetCal = enriched.calendarId ?: settings.defaultTargetCalendarId
                    if (targetCal > 0L && CalendarContractSyncEngine.hasPermissions(context)) {
                        val evId = withContext(Dispatchers.IO) {
                            CalendarContractSyncEngine.upsertSingleEvent(context, enriched, targetCal, settings.includeEmojisInGoogleCalendar)
                        }
                        if (evId != null) dao.upsertEvent(enriched.copy(calendarEventId = evId, calendarId = targetCal))
                    }
                    FsCalendarSyncWorker.triggerImmediate(context)
                    Toast.makeText(context, "Standby converted to $flt ($dest)", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Smart Import Staging Sheet (Share-Sheet ACTION_SEND + In-App Screenshot Scanner)
    pendingImport?.let { imp ->
        val cals = remember { CalendarContractSyncEngine.listWritableCalendars(context) }
        ImportStagingBottomSheet(
            importResult = imp,
            calendars = cals,
            defaultCalendarId = settings.defaultTargetCalendarId,
            zone = zone,
            onDismiss = { pendingImport = null },
            onConfirmImport = { selected, targetCalId, attachSource ->
                pendingImport = null
                scope.launch {
                    dao.upsertEvents(selected)
                    if (targetCalId > 0L) {
                        val calName = cals.firstOrNull { it.id == targetCalId }?.displayName ?: settings.defaultTargetCalendarName
                        dao.upsertSettings(settings.copy(defaultTargetCalendarId = targetCalId, defaultTargetCalendarName = calName))
                    }
                    if (attachSource && imp.sourceImageUri != null) {
                        selected.forEach { ev ->
                            vault.attachUri(ev.id, imp.sourceImageUri, "Imported Screenshot")
                        }
                    }
                    if (targetCalId > 0L && CalendarContractSyncEngine.hasPermissions(context)) {
                        val synced = CalendarContractSyncEngine.pushEvents(context, selected, targetCalId, settings.includeEmojisInGoogleCalendar)
                        selected.forEach { e ->
                            synced[e.id]?.let { evId -> dao.upsertEvent(e.copy(calendarEventId = evId, calendarId = targetCalId)) }
                        }
                    }
                    FsCalendarSyncWorker.triggerImmediate(context)
                    Toast.makeText(context, "Added ${selected.size} event(s) to FS Calendar", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    // Paste Roster / Booking Text Dialog
    if (showPasteTextDialog) {
        var text by remember {
            mutableStateOf("DEC 2026 LOCAL\n02 JED 1182C\n05 KUL 848\n10 WASHINGTON 707C\n14 PSBY\n18 LVE\n22 OFF")
        }
        Dialog(onDismissRequest = { showPasteTextDialog = false }) {
            Surface(shape = RoundedCornerShape(16.dp), color = FsCalendarTheme.CardSurface, border = BorderStroke(1.dp, FsCalendarTheme.GridBorder)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("PASTE ROSTER OR BOOKING TEXT", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.SentinelCyan)
                    OutlinedTextField(value = text, onValueChange = { text = it }, minLines = 6, maxLines = 10, colors = fsCalFieldColors(), modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showPasteTextDialog = false }) { Text("Cancel", color = FsCalendarTheme.TextSecondary) }
                        Button(
                            onClick = {
                                showPasteTextDialog = false
                                pendingImport = SmartImageEventParser.parseRawText(text, settings)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.SentinelCyan)
                        ) { Text("Parse", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }

    if (showSettings) {
        FsCalendarSettingsDialog(
            settings = settings,
            onDismiss = { showSettings = false },
            onSave = { updated ->
                showSettings = false
                scope.launch {
                    dao.upsertSettings(updated)
                    FsCalendarSyncWorker.triggerImmediate(context)
                    Toast.makeText(context, "FS Calendar settings saved", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}
