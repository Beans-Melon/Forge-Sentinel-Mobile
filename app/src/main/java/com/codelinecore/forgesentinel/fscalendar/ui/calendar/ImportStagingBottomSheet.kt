package com.codelinecore.forgesentinel.fscalendar.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.codelinecore.forgesentinel.fscalendar.data.local.CalendarSettingsEntity
import com.codelinecore.forgesentinel.fscalendar.data.local.EventCategory
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.codelinecore.forgesentinel.fscalendar.data.sync.DeviceCalendarLayer
import com.codelinecore.forgesentinel.fscalendar.domain.parser.SmartImportResult
import com.codelinecore.forgesentinel.fscalendar.domain.parser.SmartImportType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ImportStagingBottomSheet(
    importResult: SmartImportResult,
    calendars: List<DeviceCalendarLayer>,
    defaultCalendarId: Long,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onConfirmImport: (events: List<FsEventEntity>, targetCalendarId: Long, attachSourceScreenshot: Boolean) -> Unit
) {
    val itemsList = remember { mutableStateListOf<FsEventEntity>().apply { addAll(importResult.events) } }
    var targetCalId by remember {
        mutableStateOf(if (defaultCalendarId > 0L) defaultCalendarId else (calendars.firstOrNull()?.id ?: -1L))
    }
    var excludeOff by remember { mutableStateOf(false) }
    var saveScreenshotToVault by remember { mutableStateOf(importResult.sourceImageUri != null) }
    val dateFmt = remember { DateTimeFormatter.ofPattern("dd MMM", Locale.US) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(20.dp),
            color = FsCalendarTheme.CardSurface,
            border = BorderStroke(1.dp, FsCalendarTheme.SentinelCyan.copy(alpha = 0.6f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = if (importResult.importType == SmartImportType.MONTHLY_ROSTER_GRID) {
                        "SMART IMPORT • MONTHLY ROSTER GRID"
                    } else {
                        "SMART IMPORT • BOOKING / TICKET"
                    },
                    style = FsCalendarTheme.MonoBadge,
                    color = FsCalendarTheme.SentinelCyan
                )
                Text(
                    text = "${importResult.detectedHeader} • ${itemsList.count { it.includeInSync }}/${itemsList.size} selected",
                    color = FsCalendarTheme.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (importResult.importType == SmartImportType.MONTHLY_ROSTER_GRID) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                excludeOff = false
                                for (i in itemsList.indices) itemsList[i] = itemsList[i].copy(includeInSync = true)
                            },
                            border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
                            modifier = Modifier.weight(1f)
                        ) { Text("Select All", color = FsCalendarTheme.TextPrimary, fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = {
                                excludeOff = !excludeOff
                                for (i in itemsList.indices) {
                                    val isOff = itemsList[i].category == EventCategory.OFF_REST
                                    itemsList[i] = itemsList[i].copy(includeInSync = !(excludeOff && isOff))
                                }
                            },
                            border = BorderStroke(1.dp, if (excludeOff) FsCalendarTheme.ForgeAmber else FsCalendarTheme.GridBorder),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (excludeOff) "OFF Excluded" else "Exclude OFF",
                                color = if (excludeOff) FsCalendarTheme.ForgeAmber else FsCalendarTheme.TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (importResult.sourceImageUri != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(FsCalendarTheme.BgObsidian)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Save screenshot to Offline Pass Vault", color = FsCalendarTheme.TextPrimary, fontSize = 12.sp)
                        Switch(
                            checked = saveScreenshotToVault,
                            onCheckedChange = { saveScreenshotToVault = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = FsCalendarTheme.EmeraldPulse)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (calendars.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        calendars.forEach { cal ->
                            val sel = cal.id == targetCalId
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (sel) FsCalendarTheme.EmeraldPulse.copy(alpha = 0.2f) else FsCalendarTheme.BgObsidian,
                                border = BorderStroke(1.dp, if (sel) FsCalendarTheme.EmeraldPulse else FsCalendarTheme.GridBorder),
                                modifier = Modifier.clickable { targetCalId = cal.id }
                            ) {
                                Text(cal.displayName, fontSize = 11.sp, color = if (sel) FsCalendarTheme.EmeraldPulse else FsCalendarTheme.TextSecondary, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                HorizontalDivider(color = FsCalendarTheme.GridBorder)

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(itemsList.indices.toList()) { idx ->
                        val ev = itemsList[idx]
                        val acc = FsCalendarTheme.accentForCategory(ev.category)
                        val startStr = Instant.ofEpochMilli(ev.startMillis).atZone(zone).format(dateFmt)
                        val endStr = Instant.ofEpochMilli((ev.endMillis - 1L).coerceAtLeast(ev.startMillis)).atZone(zone).format(dateFmt)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(FsCalendarTheme.BgObsidian)
                                .border(1.dp, FsCalendarTheme.GridBorder, RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(ev.emojiPrefix, fontSize = 18.sp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${ev.category} • $startStr – $endStr", style = FsCalendarTheme.MonoTime, color = acc)
                                Text(ev.title, color = FsCalendarTheme.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                if (ev.location.isNotBlank()) {
                                    Text(ev.location, color = FsCalendarTheme.TextSecondary, fontSize = 11.sp)
                                }
                            }
                            Switch(
                                checked = ev.includeInSync,
                                onCheckedChange = { checked -> itemsList[idx] = ev.copy(includeInSync = checked) },
                                colors = SwitchDefaults.colors(checkedTrackColor = FsCalendarTheme.SentinelCyan)
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = FsCalendarTheme.TextSecondary) }
                    Button(
                        onClick = {
                            onConfirmImport(
                                itemsList.filter { it.includeInSync },
                                targetCalId,
                                saveScreenshotToVault
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.SentinelCyan)
                    ) {
                        Text("Add to FS Calendar & Sync", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun FsCalendarSettingsDialog(
    settings: CalendarSettingsEntity,
    onDismiss: () -> Unit,
    onSave: (CalendarSettingsEntity) -> Unit
) {
    var person by remember { mutableStateOf(settings.personLabel) }
    var airline by remember { mutableStateOf(settings.airlinePrefix) }
    var base by remember { mutableStateOf(settings.baseIata) }
    var emojisInGcal by remember { mutableStateOf(settings.includeEmojisInGoogleCalendar) }
    var homeOrigin by remember { mutableStateOf(settings.homeOriginLabel) }
    var provider by remember { mutableStateOf(settings.flightApiProvider) }
    var flightKey by remember { mutableStateOf(settings.flightApiKey) }
    var routesKey by remember { mutableStateOf(settings.googleRoutesApiKey) }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 650.dp),
            shape = RoundedCornerShape(18.dp),
            color = FsCalendarTheme.CardSurface,
            border = BorderStroke(1.dp, FsCalendarTheme.GridBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("FS CALENDAR SETTINGS", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.SentinelCyan)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = person, onValueChange = { person = it }, label = { Text("Spouse/Crew") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = airline, onValueChange = { airline = it.uppercase(Locale.US).take(3) }, label = { Text("Airline") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.weight(0.6f))
                    OutlinedTextField(value = base, onValueChange = { base = it.uppercase(Locale.US).take(3) }, label = { Text("Base") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.weight(0.6f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FsCalendarTheme.BgObsidian).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Include Emojis in Google Calendar Titles", color = FsCalendarTheme.TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = emojisInGcal, onCheckedChange = { emojisInGcal = it }, colors = SwitchDefaults.colors(checkedTrackColor = FsCalendarTheme.SentinelCyan))
                }
                OutlinedTextField(value = homeOrigin, onValueChange = { homeOrigin = it }, label = { Text("Home Origin (Commute)") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("AERODATABOX", "AVIATIONSTACK").forEach { p ->
                        val active = provider == p
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) FsCalendarTheme.SentinelCyan.copy(alpha = 0.2f) else FsCalendarTheme.BgObsidian,
                            border = BorderStroke(1.dp, if (active) FsCalendarTheme.SentinelCyan else FsCalendarTheme.GridBorder),
                            modifier = Modifier.weight(1f).clickable { provider = p }
                        ) { Text(p, style = FsCalendarTheme.MonoTime, color = if (active) FsCalendarTheme.SentinelCyan else FsCalendarTheme.TextSecondary, modifier = Modifier.padding(10.dp)) }
                    }
                }
                OutlinedTextField(value = flightKey, onValueChange = { flightKey = it }, label = { Text("Flight Telemetry API Key (Optional)") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = routesKey, onValueChange = { routesKey = it }, label = { Text("Google Routes API Key (Optional)") }, singleLine = true, colors = fsCalFieldColors(), modifier = Modifier.fillMaxWidth())

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = FsCalendarTheme.TextSecondary) }
                    Button(
                        onClick = {
                            onSave(
                                settings.copy(
                                    personLabel = person.ifBlank { "Kamille" },
                                    airlinePrefix = airline.ifBlank { "QR" },
                                    baseIata = base.ifBlank { "DOH" },
                                    includeEmojisInGoogleCalendar = emojisInGcal,
                                    homeOriginLabel = homeOrigin.ifBlank { "Al Nasr, Doha" },
                                    flightApiProvider = provider,
                                    flightApiKey = flightKey.trim(),
                                    googleRoutesApiKey = routesKey.trim()
                                )
                            )
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = FsCalendarTheme.SentinelCyan)
                    ) { Text("Save", color = FsCalendarTheme.BgObsidian, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}
