package com.codelinecore.forgesentinel.crewroster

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.mutableStateListOf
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
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun fsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = CrewRosterTheme.SentinelCyan,
    unfocusedBorderColor = CrewRosterTheme.CardBorder,
    focusedTextColor = CrewRosterTheme.TextPrimary,
    unfocusedTextColor = CrewRosterTheme.TextPrimary,
    focusedLabelColor = CrewRosterTheme.SentinelCyan,
    unfocusedLabelColor = CrewRosterTheme.TextSecondary,
    cursorColor = CrewRosterTheme.SentinelCyan
)

@Composable
fun EmojiBadgeBox(emoji: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CrewRosterTheme.CardSurface)
            .border(1.dp, CrewRosterTheme.CardBorder, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(text = emoji.ifBlank { "📅" }, fontSize = 17.sp)
    }
}

@Composable
fun EmojiTagPicker(
    selectedEmoji: String,
    onSelect: (String) -> Unit
) {
    val tabNames = remember { CalendarEmojiMapper.PICKER_TABS.keys.toList() }
    var activeTab by remember { mutableStateOf(tabNames.first()) }
    val emojis = CalendarEmojiMapper.PICKER_TABS[activeTab].orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CrewRosterTheme.BgObsidian)
            .border(1.dp, CrewRosterTheme.CardBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "EMOJI TAG PICKER",
                style = CrewRosterTheme.MonoBadgeStyle,
                color = CrewRosterTheme.TextSecondary
            )
            EmojiBadgeBox(emoji = selectedEmoji)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tabNames.forEach { tab ->
                val isSelected = tab == activeTab
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) CrewRosterTheme.SentinelCyan.copy(alpha = 0.18f) else CrewRosterTheme.CardSurface,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) CrewRosterTheme.SentinelCyan else CrewRosterTheme.CardBorder
                    ),
                    modifier = Modifier.clickable { activeTab = tab }
                ) {
                    Text(
                        text = tab,
                        color = if (isSelected) CrewRosterTheme.SentinelCyan else CrewRosterTheme.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            emojis.forEach { emoji ->
                val isChosen = selectedEmoji == emoji
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (isChosen) CrewRosterTheme.SentinelCyan.copy(alpha = 0.22f)
                            else CrewRosterTheme.CardSurface
                        )
                        .border(
                            1.dp,
                            if (isChosen) CrewRosterTheme.SentinelCyan else CrewRosterTheme.CardBorder,
                            RoundedCornerShape(9.dp)
                        )
                        .clickable { onSelect(emoji) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = emoji, fontSize = 17.sp)
                }
            }
        }
    }
}

@Composable
fun RosterReviewDialog(
    parseResult: RosterParseResult,
    calendars: List<DeviceCalendarInfo>,
    selectedCalendarId: Long,
    onDismiss: () -> Unit,
    onConfirmSaveAndSync: (entries: List<RosterEntryEntity>, targetCalendarId: Long, syncNow: Boolean) -> Unit
) {
    val editableList = remember { mutableStateListOf<RosterEntryEntity>().apply { addAll(parseResult.entries) } }
    var chosenCalId by remember {
        mutableStateOf(
            if (selectedCalendarId > 0L) selectedCalendarId else (calendars.firstOrNull()?.id ?: -1L)
        )
    }
    var excludeOff by remember { mutableStateOf(false) }
    val dateFmt = remember {
        SimpleDateFormat("dd MMM", Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Qatar") }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(18.dp),
            color = CrewRosterTheme.CardSurface,
            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "REVIEW PARSED ROSTER",
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.SentinelCyan
                )
                Text(
                    text = "${parseResult.detectedHeader} • ${editableList.size} entries detected",
                    color = CrewRosterTheme.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Quick Select All / Exclude OFF filter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            excludeOff = false
                            for (i in editableList.indices) {
                                editableList[i] = editableList[i].copy(includeInSync = true)
                            }
                        },
                        border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Select All", color = CrewRosterTheme.TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            excludeOff = !excludeOff
                            for (i in editableList.indices) {
                                val item = editableList[i]
                                val isOff = item.dutyType == DutyType.OFF || item.dutyType == DutyType.REST
                                editableList[i] = item.copy(includeInSync = !(excludeOff && isOff))
                            }
                        },
                        border = BorderStroke(
                            1.dp,
                            if (excludeOff) CrewRosterTheme.ForgeAmber else CrewRosterTheme.CardBorder
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (excludeOff) "OFF Excluded" else "Exclude OFF Days",
                            color = if (excludeOff) CrewRosterTheme.ForgeAmber else CrewRosterTheme.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                if (calendars.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "TARGET GOOGLE CALENDAR",
                        style = CrewRosterTheme.MonoBadgeStyle,
                        color = CrewRosterTheme.TextSecondary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        calendars.forEach { cal ->
                            val selected = cal.id == chosenCalId
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) CrewRosterTheme.EmeraldPulse.copy(alpha = 0.18f) else CrewRosterTheme.BgObsidian,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) CrewRosterTheme.EmeraldPulse else CrewRosterTheme.CardBorder
                                ),
                                modifier = Modifier.clickable { chosenCalId = cal.id }
                            ) {
                                Text(
                                    text = cal.displayName + if (cal.isPrimary) " (Primary)" else "",
                                    color = if (selected) CrewRosterTheme.EmeraldPulse else CrewRosterTheme.TextSecondary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = CrewRosterTheme.CardBorder)

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(editableList.indices.toList()) { idx ->
                        val item = editableList[idx]
                        val rangeStr = "${dateFmt.format(Date(item.startMillis))} – ${
                            dateFmt.format(Date((item.endMillis - 1L).coerceAtLeast(item.startMillis)))
                        }"
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CrewRosterTheme.BgObsidian)
                                .border(1.dp, CrewRosterTheme.CardBorder, RoundedCornerShape(12.dp))
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                EmojiBadgeBox(emoji = item.emojiPrefix)
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${item.dutyType} • $rangeStr",
                                        style = CrewRosterTheme.MonoBadgeStyle,
                                        color = CrewRosterTheme.SentinelCyan
                                    )
                                    Text(
                                        text = item.title,
                                        color = CrewRosterTheme.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Switch(
                                    checked = item.includeInSync,
                                    onCheckedChange = { checked ->
                                        editableList[idx] = item.copy(includeInSync = checked)
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = CrewRosterTheme.BgObsidian,
                                        checkedTrackColor = CrewRosterTheme.EmeraldPulse
                                    )
                                )
                            }
                            if (item.dutyType == DutyType.FLIGHT) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = item.flightNumber.orEmpty(),
                                        onValueChange = { v ->
                                            editableList[idx] = item.copy(flightNumber = v.uppercase(Locale.US))
                                        },
                                        label = { Text("Flight #", fontSize = 11.sp) },
                                        singleLine = true,
                                        colors = fsFieldColors(),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = item.destinationIata.orEmpty(),
                                        onValueChange = { v ->
                                            val up = v.uppercase(Locale.US).take(3)
                                            val meta = CalendarEmojiMapper.resolveAirport(up)
                                            editableList[idx] = item.copy(
                                                destinationIata = up,
                                                destinationCity = meta?.city ?: item.destinationCity,
                                                emojiPrefix = CalendarEmojiMapper.prefixForDuty(DutyType.FLIGHT, up)
                                            )
                                        },
                                        label = { Text("IATA", fontSize = 11.sp) },
                                        singleLine = true,
                                        colors = fsFieldColors(),
                                        modifier = Modifier.weight(0.8f)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = CrewRosterTheme.TextSecondary)
                    }
                    OutlinedButton(
                        onClick = { onConfirmSaveAndSync(editableList.toList(), chosenCalId, false) },
                        border = BorderStroke(1.dp, CrewRosterTheme.CardBorder),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Save Local", color = CrewRosterTheme.TextPrimary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { onConfirmSaveAndSync(editableList.toList(), chosenCalId, true) },
                        colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.SentinelCyan),
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Text("Save & Sync", color = CrewRosterTheme.BgObsidian, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun StandbyActivationDialog(
    standbyEntry: RosterEntryEntity,
    airlinePrefix: String,
    onDismiss: () -> Unit,
    onActivate: (flightNumber: String, destIata: String, tripDays: Int) -> Unit
) {
    var flightNum by remember { mutableStateOf("$airlinePrefix ") }
    var destIata by remember { mutableStateOf("") }
    var tripDays by remember { mutableIntStateOf(2) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = CrewRosterTheme.CardSurface,
            border = BorderStroke(1.dp, CrewRosterTheme.ForgeAmber)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "⏳ STANDBY ACTIVATED",
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.ForgeAmber
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Convert ${standbyEntry.title} into an active flight trip, fetch live telemetry & update Google Calendar.",
                    color = CrewRosterTheme.TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = flightNum,
                    onValueChange = { flightNum = it.uppercase(Locale.US) },
                    label = { Text("Assigned Flight # (e.g. QR 707)") },
                    singleLine = true,
                    colors = fsFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = destIata,
                    onValueChange = { destIata = it.uppercase(Locale.US).take(3) },
                    label = { Text("Destination IATA (e.g. IAD, MAD, BKK)") },
                    singleLine = true,
                    colors = fsFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Trip Span (Days): $tripDays", color = CrewRosterTheme.TextPrimary, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { if (tripDays > 1) tripDays-- },
                            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder)
                        ) { Text("-", color = CrewRosterTheme.TextPrimary) }
                        OutlinedButton(
                            onClick = { if (tripDays < 10) tripDays++ },
                            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder)
                        ) { Text("+", color = CrewRosterTheme.TextPrimary) }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = CrewRosterTheme.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (flightNum.trim().isNotBlank() && destIata.trim().length == 3) {
                                onActivate(flightNum.trim(), destIata.trim(), tripDays)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.ForgeAmber)
                    ) {
                        Text("Convert & Sync", color = CrewRosterTheme.BgObsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun EventEditDialog(
    initialEntry: RosterEntryEntity?,
    config: HouseholdConfigEntity,
    onDismiss: () -> Unit,
    onSave: (RosterEntryEntity) -> Unit
) {
    val dutyTypes = listOf(DutyType.FLIGHT, DutyType.STANDBY, DutyType.LEAVE, DutyType.OFF, DutyType.FAMILY)
    var dutyType by remember { mutableStateOf(initialEntry?.dutyType ?: DutyType.FLIGHT) }
    var title by remember { mutableStateOf(initialEntry?.title ?: "") }
    var flightNum by remember { mutableStateOf(initialEntry?.flightNumber ?: "${config.airlinePrefix} ") }
    var destIata by remember { mutableStateOf(initialEntry?.destinationIata ?: "") }
    var emoji by remember {
        mutableStateOf(
            initialEntry?.emojiPrefix ?: CalendarEmojiMapper.prefixForDuty(dutyType, destIata)
        )
    }
    var daysCount by remember {
        mutableIntStateOf(
            if (initialEntry != null) {
                ((initialEntry.endMillis - initialEntry.startMillis) / 86_400_000L).toInt().coerceAtLeast(1)
            } else 2
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 650.dp),
            shape = RoundedCornerShape(18.dp),
            color = CrewRosterTheme.CardSurface,
            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (initialEntry == null) "NEW FS CALENDAR EVENT" else "EDIT EVENT & EMOJI",
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.SentinelCyan
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    dutyTypes.forEach { dt ->
                        val active = dutyType == dt
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) CrewRosterTheme.SentinelCyan.copy(alpha = 0.2f) else CrewRosterTheme.BgObsidian,
                            border = BorderStroke(1.dp, if (active) CrewRosterTheme.SentinelCyan else CrewRosterTheme.CardBorder),
                            modifier = Modifier.clickable {
                                dutyType = dt
                                emoji = CalendarEmojiMapper.prefixForDuty(dt, destIata)
                            }
                        ) {
                            Text(
                                text = dt,
                                color = if (active) CrewRosterTheme.SentinelCyan else CrewRosterTheme.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Event Title") },
                    singleLine = true,
                    colors = fsFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (dutyType == DutyType.FLIGHT) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = flightNum,
                            onValueChange = { flightNum = it.uppercase(Locale.US) },
                            label = { Text("Flight #") },
                            singleLine = true,
                            colors = fsFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = destIata,
                            onValueChange = { v ->
                                destIata = v.uppercase(Locale.US).take(3)
                                if (destIata.length == 3) {
                                    emoji = CalendarEmojiMapper.prefixForDuty(DutyType.FLIGHT, destIata)
                                }
                            },
                            label = { Text("Dest IATA") },
                            singleLine = true,
                            colors = fsFieldColors(),
                            modifier = Modifier.weight(0.8f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Duration: $daysCount day(s)", color = CrewRosterTheme.TextPrimary, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { if (daysCount > 1) daysCount-- }) { Text("-", color = CrewRosterTheme.TextPrimary) }
                        OutlinedButton(onClick = { if (daysCount < 30) daysCount++ }) { Text("+", color = CrewRosterTheme.TextPrimary) }
                    }
                }

                EmojiTagPicker(selectedEmoji = emoji, onSelect = { emoji = it })

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = CrewRosterTheme.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val now = initialEntry?.startMillis ?: System.currentTimeMillis()
                            val end = now + daysCount * 86_400_000L
                            val meta = CalendarEmojiMapper.resolveAirport(destIata)
                            val resolvedTitle = title.ifBlank {
                                when (dutyType) {
                                    DutyType.FLIGHT -> "${config.crewName} Flight: ${meta?.city ?: destIata.ifBlank { "Trip" }}"
                                    DutyType.STANDBY -> "${config.crewName} Standby (PSBY)"
                                    DutyType.LEAVE -> "${config.crewName} Annual Leave (LVE)"
                                    DutyType.OFF -> "${config.crewName} OFF"
                                    else -> "Family Event"
                                }
                            }
                            val dedupe = initialEntry?.rosterDedupeId
                                ?: "${SimpleDateFormat("yyyy-MM", Locale.US).format(Date(now))}-${dutyType}-${destIata.ifBlank { (now % 10000).toString() }}"
                            val out = (initialEntry ?: RosterEntryEntity(
                                rosterDedupeId = dedupe,
                                crewLabel = config.crewName,
                                dutyType = dutyType,
                                title = resolvedTitle,
                                startMillis = now,
                                endMillis = end
                            )).copy(
                                dutyType = dutyType,
                                title = resolvedTitle,
                                flightNumber = if (dutyType == DutyType.FLIGHT) flightNum.trim().ifBlank { null } else null,
                                destinationIata = if (dutyType == DutyType.FLIGHT) destIata.trim().ifBlank { null } else null,
                                destinationCity = meta?.city ?: initialEntry?.destinationCity,
                                startMillis = now,
                                endMillis = end,
                                emojiPrefix = emoji,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                            onSave(out)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.SentinelCyan)
                    ) {
                        Text("Save Event", color = CrewRosterTheme.BgObsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun EventDetailSheetDialog(
    entry: RosterEntryEntity,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val dao = remember { CrewRosterDatabase.getInstance(context).crewRosterDao() }
    val vault = remember { EventAttachmentVault(context) }
    val scope = rememberCoroutineScope()

    val checklist by dao.observeChecklist(entry.id).collectAsState(initial = emptyList())
    val attachments by dao.observeAttachments(entry.id).collectAsState(initial = emptyList())
    var viewingAttachment by remember { mutableStateOf<EventAttachmentEntity?>(null) }

    LaunchedEffect(entry.id) {
        PreFlightChecklistWorker.ensureChecklistGenerated(dao, entry)
    }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch { vault.importDocument(entry.id, uri) }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 660.dp),
            shape = RoundedCornerShape(18.dp),
            color = CrewRosterTheme.CardSurface,
            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EmojiBadgeBox(emoji = entry.emojiPrefix)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "VAULT & PRE-FLIGHT CHECKLIST",
                            style = CrewRosterTheme.MonoBadgeStyle,
                            color = CrewRosterTheme.SentinelCyan
                        )
                        Text(
                            text = entry.title,
                            color = CrewRosterTheme.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                HorizontalDivider(color = CrewRosterTheme.CardBorder)

                // Attachment Vault Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "🎫 OFFLINE TICKET & PASS VAULT",
                        style = CrewRosterTheme.MonoBadgeStyle,
                        color = CrewRosterTheme.ForgeAmber
                    )
                    OutlinedButton(
                        onClick = { docPicker.launch(arrayOf("image/*", "application/pdf")) },
                        border = BorderStroke(1.dp, CrewRosterTheme.ForgeAmber)
                    ) {
                        Text("+ Attach Pass", color = CrewRosterTheme.ForgeAmber, fontSize = 11.sp)
                    }
                }

                if (attachments.isEmpty()) {
                    Text(
                        text = "No passes stored offline yet. Attach hotel vouchers, boarding passes, or QR codes for instant max-brightness viewing.",
                        color = CrewRosterTheme.TextSecondary,
                        fontSize = 12.sp
                    )
                } else {
                    attachments.forEach { att ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(CrewRosterTheme.BgObsidian)
                                .border(1.dp, CrewRosterTheme.CardBorder, RoundedCornerShape(10.dp))
                                .clickable { viewingAttachment = att }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (att.mimeType.contains("pdf")) "📄" else "🖼️", fontSize = 18.sp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(att.displayName, color = CrewRosterTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text("Tap for Max-Brightness Pass Viewer", color = CrewRosterTheme.SentinelCyan, fontSize = 11.sp)
                            }
                            TextButton(onClick = { scope.launch { vault.deleteAttachment(att) } }) {
                                Text("Remove", color = CrewRosterTheme.CrimsonSignal, fontSize = 11.sp)
                            }
                        }
                    }
                }

                HorizontalDivider(color = CrewRosterTheme.CardBorder)

                // Checklist Section
                Text(
                    text = "🧳 TAILORED PACKING CHECKLIST",
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.EmeraldPulse
                )
                checklist.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CrewRosterTheme.BgObsidian)
                            .clickable {
                                scope.launch { dao.setChecklistChecked(item.id, !item.isChecked) }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = item.isChecked,
                            onCheckedChange = { checked ->
                                scope.launch { dao.setChecklistChecked(item.id, checked) }
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = CrewRosterTheme.EmeraldPulse,
                                uncheckedColor = CrewRosterTheme.TextSecondary
                            )
                        )
                        Column {
                            Text(
                                text = item.label,
                                color = if (item.isChecked) CrewRosterTheme.TextSecondary else CrewRosterTheme.TextPrimary,
                                fontSize = 13.sp
                            )
                            Text(
                                text = item.category,
                                color = CrewRosterTheme.SlateMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.SentinelCyan)
                    ) {
                        Text("Done", color = CrewRosterTheme.BgObsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    viewingAttachment?.let { att ->
        OfflinePassViewerDialog(attachment = att, onDismiss = { viewingAttachment = null })
    }
}

@Composable
fun OfflinePassViewerDialog(
    attachment: EventAttachmentEntity,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    // Boost screen brightness to 100% while displaying QR / boarding pass, then restore on exit
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val prevBrightness = window?.attributes?.screenBrightness ?: -1f
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = 1.0f
            window.attributes = lp
        }
        onDispose {
            if (window != null) {
                val lp = window.attributes
                lp.screenBrightness = prevBrightness
                window.attributes = lp
            }
        }
    }

    val renderedBitmap = remember(attachment.localPath) {
        runCatching {
            val file = File(attachment.localPath)
            if (!file.exists()) return@runCatching null
            if (attachment.mimeType.contains("pdf")) {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        if (renderer.pageCount > 0) {
                            renderer.openPage(0).use { page ->
                                val bmp = android.graphics.Bitmap.createBitmap(
                                    page.width * 2,
                                    page.height * 2,
                                    android.graphics.Bitmap.Config.ARGB_8888
                                )
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                bmp
                            }
                        } else null
                    }
                }
            } else {
                BitmapFactory.decodeFile(file.absolutePath)
            }
        }.getOrNull()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "MAX BRIGHTNESS • OFFLINE PASS",
                            style = CrewRosterTheme.MonoBadgeStyle,
                            color = CrewRosterTheme.EmeraldPulse
                        )
                        Text(
                            text = attachment.displayName,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.CardSurface)
                    ) {
                        Text("Close", color = Color.White)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    if (renderedBitmap != null) {
                        Image(
                            bitmap = renderedBitmap.asImageBitmap(),
                            contentDescription = attachment.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text("Unable to preview file.", color = Color.Black)
                    }
                }
            }
        }
    }
}

@Composable
fun FsCalendarSettingsDialog(
    config: HouseholdConfigEntity,
    onDismiss: () -> Unit,
    onSave: (HouseholdConfigEntity) -> Unit
) {
    var crewName by remember { mutableStateOf(config.crewName) }
    var airlinePrefix by remember { mutableStateOf(config.airlinePrefix) }
    var baseIata by remember { mutableStateOf(config.baseIata) }
    var includeEmojis by remember { mutableStateOf(config.includeEmojisInCalendar) }
    var homeOrigin by remember { mutableStateOf(config.homeOriginLabel) }
    var provider by remember { mutableStateOf(config.flightApiProvider) }
    var flightApiKey by remember { mutableStateOf(config.flightApiKey) }
    var routesApiKey by remember { mutableStateOf(config.googleRoutesApiKey) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 660.dp),
            shape = RoundedCornerShape(18.dp),
            color = CrewRosterTheme.CardSurface,
            border = BorderStroke(1.dp, CrewRosterTheme.CardBorder)
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "FS CALENDAR SETTINGS",
                    style = CrewRosterTheme.MonoBadgeStyle,
                    color = CrewRosterTheme.SentinelCyan
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = crewName,
                        onValueChange = { crewName = it },
                        label = { Text("Crew Label") },
                        singleLine = true,
                        colors = fsFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = airlinePrefix,
                        onValueChange = { airlinePrefix = it.uppercase(Locale.US).take(3) },
                        label = { Text("Airline") },
                        singleLine = true,
                        colors = fsFieldColors(),
                        modifier = Modifier.weight(0.6f)
                    )
                    OutlinedTextField(
                        value = baseIata,
                        onValueChange = { baseIata = it.uppercase(Locale.US).take(3) },
                        label = { Text("Base") },
                        singleLine = true,
                        colors = fsFieldColors(),
                        modifier = Modifier.weight(0.6f)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(CrewRosterTheme.BgObsidian)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Include Emojis in Google Calendar Titles",
                            color = CrewRosterTheme.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "Adds ✈️🇺🇸, ⏳🇶🇦, 🌴 prefixes when syncing",
                            color = CrewRosterTheme.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = includeEmojis,
                        onCheckedChange = { includeEmojis = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = CrewRosterTheme.BgObsidian,
                            checkedTrackColor = CrewRosterTheme.SentinelCyan
                        )
                    )
                }

                OutlinedTextField(
                    value = homeOrigin,
                    onValueChange = { homeOrigin = it },
                    label = { Text("Home Origin (Doha Commute)") },
                    singleLine = true,
                    colors = fsFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("AERODATABOX", "AVIATIONSTACK").forEach { p ->
                        val active = provider == p
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) CrewRosterTheme.SentinelCyan.copy(alpha = 0.2f) else CrewRosterTheme.BgObsidian,
                            border = BorderStroke(1.dp, if (active) CrewRosterTheme.SentinelCyan else CrewRosterTheme.CardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { provider = p }
                        ) {
                            Text(
                                text = p,
                                color = if (active) CrewRosterTheme.SentinelCyan else CrewRosterTheme.TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = flightApiKey,
                    onValueChange = { flightApiKey = it },
                    label = { Text("Flight Telemetry API Key (Optional)") },
                    singleLine = true,
                    colors = fsFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = routesApiKey,
                    onValueChange = { routesApiKey = it },
                    label = { Text("Google Routes/Distance API Key (Optional)") },
                    singleLine = true,
                    colors = fsFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel", color = CrewRosterTheme.TextSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onSave(
                                config.copy(
                                    crewName = crewName.ifBlank { "Kamille" },
                                    airlinePrefix = airlinePrefix.ifBlank { "QR" },
                                    baseIata = baseIata.ifBlank { "DOH" },
                                    includeEmojisInCalendar = includeEmojis,
                                    homeOriginLabel = homeOrigin.ifBlank { "Al Nasr, Doha" },
                                    flightApiProvider = provider,
                                    flightApiKey = flightApiKey.trim(),
                                    googleRoutesApiKey = routesApiKey.trim()
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CrewRosterTheme.SentinelCyan)
                    ) {
                        Text("Save Settings", color = CrewRosterTheme.BgObsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
