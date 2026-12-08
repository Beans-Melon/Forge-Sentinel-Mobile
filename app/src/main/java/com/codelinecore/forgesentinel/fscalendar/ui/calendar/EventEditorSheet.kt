package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.ChecklistItemEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventAttachmentEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsCalendarDatabase
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.codelinecore.forgesentinel.fscalendar.data.sync.DeviceCalendarLayer
import com.codelinecore.forgesentinel.fscalendar.data.sync.EventAttachmentVault
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarEmojiMapper
import com.codelinecore.forgesentinel.fscalendar.domain.parser.NaturalLanguageEventParser
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun EmojiQuickBar(
    selectedEmoji: String,
    onSelect: (String) -> Unit
) {
    val tabs = remember { CalendarEmojiMapper.PICKER_TABS.keys.toList() }
    var activeTab by remember { mutableStateOf(tabs.first()) }
    val list = CalendarEmojiMapper.PICKER_TABS[activeTab].orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FsCalendarTheme.BgObsidian)
            .border(1.dp, FsCalendarTheme.GridBorder, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("EMOJI QUICK-BAR", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.TextSecondary)
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(FsCalendarTheme.CardSurface)
                    .border(1.dp, FsCalendarTheme.SentinelCyan, RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center
            ) { Text(selectedEmoji, fontSize = 17.sp) }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tabs.forEach { tab ->
                val sel = tab == activeTab
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (sel) FsCalendarTheme.SentinelCyan.copy(alpha = 0.2f) else FsCalendarTheme.CardSurface,
                    border = BorderStroke(1.dp, if (sel) FsCalendarTheme.SentinelCyan else FsCalendarTheme.GridBorder),
                    modifier = Modifier.clickable { activeTab = tab }
                ) {
                    Text(
                        text = tab,
                        color = if (sel) FsCalendarTheme.SentinelCyan else FsCalendarTheme.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            list.forEach { e ->
                val chosen = e == selectedEmoji
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (chosen) FsCalendarTheme.SentinelCyan.copy(alpha = 0.25f) else FsCalendarTheme.CardSurface)
                        .border(1.dp, if (chosen) FsCalendarTheme.SentinelCyan else FsCalendarTheme.GridBorder, RoundedCornerShape(8.dp))
                        .clickable { onSelect(e) },
                    contentAlignment = Alignment.Center
                ) { Text(e, fontSize = 16.sp) }
            }
        }
    }
}

@Composable
fun EventEditorSheet(
    initialEvent: FsEventEntity?,
    defaultDate: LocalDate,
    defaultHour: Int?,
    zone: ZoneId,
    settings: CalendarSettingsEntity,
    calendars: List<DeviceCalendarLayer>,
    onDismiss: () -> Unit,
    onSave: (FsEventEntity) -> Unit
) {
    val categories = listOf(
        EventCategory.PERSONAL, EventCategory.WORK_BIM, EventCategory.FLIGHT,
        EventCategory.FAMILY, EventCategory.STANDBY, EventCategory.LEAVE,
        EventCategory.BIRTHDAY, EventCategory.URGENT, EventCategory.OFF_REST
    )

    var quickInput by remember { mutableStateOf("") }
    var title by remember { mutableStateOf(initialEvent?.title ?: "") }
    var location by remember { mutableStateOf(initialEvent?.location ?: "") }
    var description by remember { mutableStateOf(initialEvent?.description ?: "") }
    var category by remember { mutableStateOf(initialEvent?.category ?: EventCategory.PERSONAL) }
    var emoji by remember { mutableStateOf(initialEvent?.emojiPrefix ?: "📅") }
    var isAllDay by remember { mutableStateOf(initialEvent?.isAllDay ?: (defaultHour == null)) }
    var startMillis by remember {
        mutableStateOf(
            initialEvent?.startMillis ?: if (defaultHour != null) {
                defaultDate.atTime(LocalTime.of(defaultHour.coerceIn(0, 23), 0)).atZone(zone).toInstant().toEpochMilli()
            } else {
                defaultDate.atStartOfDay(zone).toInstant().toEpochMilli()
            }
        )
    }
    var endMillis by remember {
        mutableStateOf(
            initialEvent?.endMillis ?: if (defaultHour != null) {
                startMillis + 3_600_000L
            } else {
                defaultDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            }
        )
    }
    var rrule by remember { mutableStateOf(initialEvent?.rrule ?: "") }
    var reminderMin by remember { mutableIntStateOf(initialEvent?.reminderMinutes ?: 30) }
    var attendees by remember { mutableStateOf(initialEvent?.attendeesCsv ?: "") }
    var flightNum by remember { mutableStateOf(initialEvent?.flightNumber ?: "") }
    var destIata by remember { mutableStateOf(initialEvent?.destinationIata ?: "") }
    var selectedCalId by remember {
        mutableStateOf(initialEvent?.calendarId ?: settings.defaultTargetCalendarId)
    }

    val fmt = remember { DateTimeFormatter.ofPattern("EEE dd MMM, HH:mm", Locale.US) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 700.dp),
            shape = RoundedCornerShape(18.dp),
            color = FsCalendarTheme.CardSurface,
            border = BorderStroke(1.dp, FsCalendarTheme.GridBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (initialEvent == null) "NEW FS CALENDAR EVENT" else "EDIT EVENT",
                    style = FsCalendarTheme.MonoBadge,
                    color = FsCalendarTheme.SentinelCyan
                )

                // Natural Language Quick-Add Bar
                if (initialEvent == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = quickInput,
                            onValueChange = { quickInput = it },
                            label = { Text("Quick-Add (e.g. Pickleball at Papaya Club Fri 7pm-9pm 🏓)", fontSize = 11.sp) },
                            singleLine = true,
                            colors = fsCalFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                if (quickInput.isNotBlank()) {
                                    val parsed = NaturalLanguageEventParser.parse(quickInput, zone.id)
                                    title = parsed.title
                                    location = parsed.location
                                    emoji = parsed.emoji
                                    category = parsed.category
                                    startMillis = parsed.startMillis
                                    endMillis = parsed.endMillis
                                    isAllDay = parsed.isAllDay
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.SentinelCyan)
                        ) {
                            Text("Parse", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                // Category Chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        val active = cat == category
                        val acc = FsCalendarTheme.accentForCategory(cat)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) acc.copy(alpha = 0.22f) else FsCalendarTheme.BgObsidian,
                            border = BorderStroke(1.dp, if (active) acc else FsCalendarTheme.GridBorder),
                            modifier = Modifier.clickable {
                                category = cat
                                emoji = CalendarEmojiMapper.defaultEmojiForCategory(cat, destIata)
                            }
                        ) {
                            Text(
                                text = cat,
                                style = FsCalendarTheme.MonoTime,
                                color = if (active) acc else FsCalendarTheme.TextSecondary,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    colors = fsCalFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Location") },
                    singleLine = true,
                    colors = fsCalFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (category == EventCategory.FLIGHT) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = flightNum,
                            onValueChange = { flightNum = it.uppercase(Locale.US) },
                            label = { Text("Flight # (e.g. QR 707)") },
                            singleLine = true,
                            colors = fsCalFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = destIata,
                            onValueChange = { v ->
                                destIata = v.uppercase(Locale.US).take(3)
                                if (destIata.length == 3) {
                                    emoji = CalendarEmojiMapper.defaultEmojiForCategory(EventCategory.FLIGHT, destIata)
                                }
                            },
                            label = { Text("Dest IATA") },
                            singleLine = true,
                            colors = fsCalFieldColors(),
                            modifier = Modifier.weight(0.75f)
                        )
                    }
                }

                // Timing summary + All-Day toggle + Quick shift buttons
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(FsCalendarTheme.BgObsidian)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("START: ${Instant.ofEpochMilli(startMillis).atZone(zone).format(fmt)}", style = FsCalendarTheme.MonoTime, color = FsCalendarTheme.TextPrimary)
                        Text("END:   ${Instant.ofEpochMilli(endMillis).atZone(zone).format(fmt)}", style = FsCalendarTheme.MonoTime, color = FsCalendarTheme.TextSecondary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("All-Day", color = FsCalendarTheme.TextSecondary, fontSize = 11.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = isAllDay,
                            onCheckedChange = { isAllDay = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = FsCalendarTheme.SentinelCyan)
                        )
                    }
                }

                // Recurrence (RRULE) & Reminder chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("" to "No Repeat", "FREQ=DAILY" to "Daily", "FREQ=WEEKLY" to "Weekly", "FREQ=MONTHLY" to "Monthly").forEach { (rule, label) ->
                        val active = rrule == rule
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) FsCalendarTheme.VioletAccent.copy(alpha = 0.22f) else FsCalendarTheme.BgObsidian,
                            border = BorderStroke(1.dp, if (active) FsCalendarTheme.VioletAccent else FsCalendarTheme.GridBorder),
                            modifier = Modifier.clickable { rrule = rule }
                        ) {
                            Text(label, fontSize = 11.sp, color = if (active) FsCalendarTheme.VioletAccent else FsCalendarTheme.TextSecondary, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                    }
                }

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "No Alert", 15 to "15m", 30 to "30m", 60 to "1h", 1440 to "24h").forEach { (m, label) ->
                        val active = reminderMin == m
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) FsCalendarTheme.ForgeAmber.copy(alpha = 0.22f) else FsCalendarTheme.BgObsidian,
                            border = BorderStroke(1.dp, if (active) FsCalendarTheme.ForgeAmber else FsCalendarTheme.GridBorder),
                            modifier = Modifier.clickable { reminderMin = m }
                        ) {
                            Text("🔔 $label", fontSize = 11.sp, color = if (active) FsCalendarTheme.ForgeAmber else FsCalendarTheme.TextSecondary, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                        }
                    }
                }

                if (calendars.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        calendars.forEach { cal ->
                            val sel = cal.id == selectedCalId
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (sel) FsCalendarTheme.EmeraldPulse.copy(alpha = 0.2f) else FsCalendarTheme.BgObsidian,
                                border = BorderStroke(1.dp, if (sel) FsCalendarTheme.EmeraldPulse else FsCalendarTheme.GridBorder),
                                modifier = Modifier.clickable { selectedCalId = cal.id }
                            ) {
                                Text(cal.displayName, fontSize = 11.sp, color = if (sel) FsCalendarTheme.EmeraldPulse else FsCalendarTheme.TextSecondary, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = attendees,
                    onValueChange = { attendees = it },
                    label = { Text("Attendees (optional)") },
                    singleLine = true,
                    colors = fsCalFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Notes") },
                    minLines = 2,
                    maxLines = 4,
                    colors = fsCalFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                EmojiQuickBar(selectedEmoji = emoji, onSelect = { emoji = it })

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = FsCalendarTheme.TextSecondary) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val meta = CalendarEmojiMapper.resolveAirport(destIata)
                            val resolvedTitle = title.ifBlank { quickInput.ifBlank { "Untitled Event" } }
                            val calName = calendars.firstOrNull { it.id == selectedCalId }?.displayName ?: settings.defaultTargetCalendarName
                            val entity = (initialEvent ?: FsEventEntity(
                                title = resolvedTitle,
                                startMillis = startMillis,
                                endMillis = endMillis
                            )).copy(
                                title = resolvedTitle,
                                location = location.trim(),
                                description = description.trim(),
                                category = category,
                                emojiPrefix = emoji,
                                startMillis = startMillis,
                                endMillis = endMillis.coerceAtLeast(startMillis + 1_800_000L),
                                isAllDay = isAllDay,
                                rrule = rrule.ifBlank { null },
                                reminderMinutes = reminderMin,
                                attendeesCsv = attendees.trim(),
                                flightNumber = flightNum.trim().ifBlank { null },
                                destinationIata = destIata.trim().ifBlank { null },
                                destinationCity = meta?.city ?: initialEvent?.destinationCity,
                                calendarId = if (selectedCalId > 0L) selectedCalId else null,
                                calendarLayerName = calName,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                            onSave(entity)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.SentinelCyan)
                    ) {
                        Text("Save Event", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun EventDetailDialog(
    event: FsEventEntity,
    zone: ZoneId,
    airlinePrefix: String,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onStandbyConvert: (flightNumber: String, destIata: String, tripDays: Int) -> Unit
) {
    val context = LocalContext.current
    val dao = remember { FsCalendarDatabase.getInstance(context).dao() }
    val vault = remember { EventAttachmentVault(context) }
    val scope = rememberCoroutineScope()

    val attachments by dao.observeAttachments(event.id).collectAsState(initial = emptyList())
    val checklist by dao.observeChecklist(event.id).collectAsState(initial = emptyList())
    var viewingPass by remember { mutableStateOf<EventAttachmentEntity?>(null) }
    var showStandbySwap by remember { mutableStateOf(false) }

    LaunchedEffect(event.id) {
        if (dao.getChecklistOnce(event.id).isEmpty()) {
            val defaults = buildChecklistForEvent(event)
            dao.upsertChecklistItems(defaults)
        }
    }

    val passPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch { vault.attachUri(event.id, uri) }
    }

    val acc = FsCalendarTheme.accentForCategory(event.category)
    val fmt = remember { DateTimeFormatter.ofPattern("EEE dd MMM, HH:mm", Locale.US) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(18.dp),
            color = FsCalendarTheme.CardSurface,
            border = BorderStroke(1.dp, acc.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(FsCalendarTheme.BgObsidian)
                            .border(1.dp, acc, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) { Text(event.emojiPrefix, fontSize = 19.sp) }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${event.category} • ${event.calendarLayerName}", style = FsCalendarTheme.MonoTime, color = acc)
                        Text(event.title, color = FsCalendarTheme.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Text(
                    text = if (event.isAllDay) "All-Day Event" else "${Instant.ofEpochMilli(event.startMillis).atZone(zone).format(fmt)} → ${Instant.ofEpochMilli(event.endMillis).atZone(zone).format(fmt)}",
                    style = FsCalendarTheme.MonoTime,
                    color = FsCalendarTheme.TextSecondary
                )
                if (event.location.isNotBlank()) {
                    Text("📍 ${event.location}", color = FsCalendarTheme.TextPrimary, fontSize = 12.sp)
                }
                if (!event.confirmationCode.isNullOrBlank()) {
                    Text("REF: ${event.confirmationCode}", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.EmeraldPulse)
                }
                if (event.description.isNotBlank()) {
                    Text(event.description, color = FsCalendarTheme.TextSecondary, fontSize = 12.sp)
                }

                // Contextual Flight / Standby actions
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (event.category == EventCategory.STANDBY) {
                        Button(
                            onClick = { showStandbySwap = true },
                            colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.ForgeAmber)
                        ) {
                            Text("⏳ Standby Activated", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                    if (event.category == EventCategory.FLIGHT) {
                        OutlinedButton(onClick = onRefreshTelemetry, border = BorderStroke(1.dp, FsCalendarTheme.SentinelCyan)) {
                            Text("Live Flight Telemetry", color = FsCalendarTheme.SentinelCyan, fontSize = 12.sp)
                        }
                    }
                }

                HorizontalDivider(color = FsCalendarTheme.GridBorder)

                // Offline Pass / Ticket Vault
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🎫 OFFLINE PASS VAULT", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.ForgeAmber)
                    OutlinedButton(
                        onClick = { passPicker.launch(arrayOf("image/*", "application/pdf")) },
                        border = BorderStroke(1.dp, FsCalendarTheme.ForgeAmber)
                    ) { Text("+ Attach Pass", color = FsCalendarTheme.ForgeAmber, fontSize = 11.sp) }
                }

                if (attachments.isEmpty()) {
                    Text("Attach boarding passes, QR tickets, or screenshots for max-brightness offline viewing.", color = FsCalendarTheme.TextSecondary, fontSize = 11.sp)
                } else {
                    attachments.forEach { att ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(FsCalendarTheme.BgObsidian)
                                .border(1.dp, FsCalendarTheme.GridBorder, RoundedCornerShape(10.dp))
                                .clickable { viewingPass = att }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (att.mimeType.contains("pdf")) "📄" else "🖼️", fontSize = 16.sp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(att.displayName, color = FsCalendarTheme.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("Show Pass (Max Brightness)", color = FsCalendarTheme.SentinelCyan, fontSize = 10.sp)
                            }
                            TextButton(onClick = { scope.launch { vault.delete(att) } }) {
                                Text("×", color = FsCalendarTheme.CrimsonSignal, fontSize = 16.sp)
                            }
                        }
                    }
                }

                HorizontalDivider(color = FsCalendarTheme.GridBorder)

                // Pre-Event Checklist
                Text("✓ PRE-EVENT CHECKLIST", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.EmeraldPulse)
                checklist.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(FsCalendarTheme.BgObsidian)
                            .clickable { scope.launch { dao.setChecklistChecked(item.id, !item.isChecked) } }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = item.isChecked,
                            onCheckedChange = { scope.launch { dao.setChecklistChecked(item.id, it) } },
                            colors = CheckboxDefaults.colors(checkedColor = FsCalendarTheme.EmeraldPulse)
                        )
                        Text(
                            text = item.label,
                            color = if (item.isChecked) FsCalendarTheme.TextSecondary else FsCalendarTheme.TextPrimary,
                            fontSize = 12.sp
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDelete) { Text("Delete", color = FsCalendarTheme.CrimsonSignal) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onEdit, border = BorderStroke(1.dp, FsCalendarTheme.GridBorder)) {
                            Text("Edit", color = FsCalendarTheme.TextPrimary)
                        }
                        Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.SentinelCyan)) {
                            Text("Close", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    viewingPass?.let { att ->
        OfflinePassViewerDialog(attachment = att, onDismiss = { viewingPass = null })
    }

    if (showStandbySwap) {
        var flt by remember { mutableStateOf("$airlinePrefix ") }
        var dest by remember { mutableStateOf("") }
        var days by remember { mutableIntStateOf(2) }
        Dialog(onDismissRequest = { showStandbySwap = false }) {
            Surface(shape = RoundedCornerShape(16.dp), color = FsCalendarTheme.CardSurface, border = BorderStroke(1.dp, FsCalendarTheme.ForgeAmber)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("⏳ STANDBY ACTIVATED", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.ForgeAmber)
                    OutlinedTextField(value = flt, onValueChange = { flt = it.uppercase(Locale.US) }, label = { Text("Flight # (e.g. QR 707)") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = dest, onValueChange = { dest = it.uppercase(Locale.US).take(3) }, label = { Text("Destination IATA") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Trip Days: $days", color = FsCalendarTheme.TextPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { if (days > 1) days-- }) { Text("-", color = FsCalendarTheme.TextPrimary) }
                            OutlinedButton(onClick = { if (days < 10) days++ }) { Text("+", color = FsCalendarTheme.TextPrimary) }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showStandbySwap = false }) { Text("Cancel", color = FsCalendarTheme.TextSecondary) }
                        Button(
                            onClick = {
                                if (flt.isNotBlank() && dest.length == 3) {
                                    showStandbySwap = false
                                    onStandbyConvert(flt.trim(), dest.trim(), days)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.ForgeAmber)
                        ) { Text("Convert & Sync", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

@Composable
fun OfflinePassViewerDialog(attachment: EventAttachmentEntity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val win = (context as? Activity)?.window
        val prev = win?.attributes?.screenBrightness ?: -1f
        win?.let { w -> w.attributes = w.attributes.apply { screenBrightness = 1.0f } }
        onDispose { win?.let { w -> w.attributes = w.attributes.apply { screenBrightness = prev } } }
    }
    val bitmap = remember(attachment.localPath) {
        runCatching {
            val f = File(attachment.localPath)
            if (!f.exists()) return@runCatching null
            if (attachment.mimeType.contains("pdf")) {
                ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { r ->
                        if (r.pageCount > 0) r.openPage(0).use { p ->
                            val b = android.graphics.Bitmap.createBitmap(p.width * 2, p.height * 2, android.graphics.Bitmap.Config.ARGB_8888)
                            p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            b
                        } else null
                    }
                }
            } else BitmapFactory.decodeFile(f.absolutePath)
        }.getOrNull()
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black).padding(16.dp)) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("MAX BRIGHTNESS • ${attachment.displayName}", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.EmeraldPulse)
                    Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.CardSurface)) {
                        Text("Close", color = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                    if (bitmap != null) {
                        Image(bitmap = bitmap.asImageBitmap(), contentDescription = attachment.displayName, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    } else {
                        Text("Unable to display file", color = Color.Black)
                    }
                }
            }
        }
    }
}

private fun buildChecklistForEvent(event: FsEventEntity): List<ChecklistItemEntity> {
    return when (event.category) {
        EventCategory.FLIGHT -> {
            val airport = CalendarEmojiMapper.resolveAirport(event.destinationIata)
            val list = mutableListOf(
                ChecklistItemEntity(eventId = event.id, label = "Passport, Crew ID & Visas", category = "Docs"),
                ChecklistItemEntity(eventId = event.id, label = "Universal Adapter & Power Bank", category = "Tech"),
                ChecklistItemEntity(eventId = event.id, label = "Save Boarding / Hotel Pass to Vault", category = "Docs")
            )
            when (airport?.climate) {
                "COLD" -> list.add(ChecklistItemEntity(eventId = event.id, label = "Warm Coat, Scarf & Thermal Layer", category = "Cold Climate"))
                "TROPICAL" -> list.add(ChecklistItemEntity(eventId = event.id, label = "Umbrella, Sunglasses & Breathable Wear", category = "Tropical"))
                else -> list.add(ChecklistItemEntity(eventId = event.id, label = "Light Jacket & Comfortable Shoes", category = "Packing"))
            }
            list
        }
        EventCategory.WORK_BIM -> listOf(
            ChecklistItemEntity(eventId = event.id, label = "Prepare BIM / Revit drawings & clash notes", category = "Work"),
            ChecklistItemEntity(eventId = event.id, label = "Confirm meeting link or site access", category = "Logistics")
        )
        else -> listOf(
            ChecklistItemEntity(eventId = event.id, label = "Confirm time, location & travel buffer", category = "Prep"),
            ChecklistItemEntity(eventId = event.id, label = "Attach ticket or booking screenshot if needed", category = "Vault")
        )
    }
}
