package com.codelinecore.forgesentinel.fscalendar.ui.calendar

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.codelinecore.forgesentinel.fscalendar.data.local.FsEventEntity
import com.codelinecore.forgesentinel.fscalendar.data.sync.LayoverClockSnapshot
import com.codelinecore.forgesentinel.fscalendar.domain.parser.CalendarIntelligence
import com.codelinecore.forgesentinel.fscalendar.domain.parser.MutualFreeWindow
import com.codelinecore.forgesentinel.fscalendar.domain.parser.SoloParentAlert
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun DayScheduleView(
    selectedDate: LocalDate,
    events: List<FsEventEntity>,
    zone: ZoneId,
    layoverSnapshot: LayoverClockSnapshot?,
    onEventClick: (FsEventEntity) -> Unit,
    onQuickCreateAtHour: (LocalDate, Int) -> Unit
) {
    val today = remember { LocalDate.now(zone) }
    val nowTime = LocalTime.now(zone)
    val dayEvents = remember(events, selectedDate) { FsCalendarTheme.eventsOnDate(events, selectedDate, zone) }
    val allDayEvents = dayEvents.filter { it.isAllDay }
    val timedEvents = dayEvents.filter { !it.isAllDay }
    val freeGaps = remember(dayEvents, selectedDate) {
        CalendarIntelligence.computeFreeGapsForDay(selectedDate, dayEvents, zone.id)
    }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy", Locale.US) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.US) }
    val hourHeight = 62.dp

    Column(modifier = Modifier.fillMaxSize()) {
        // Daily Command Header
        Surface(
            color = FsCalendarTheme.CardSurface,
            border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedDate.format(dateFmt).uppercase(Locale.US),
                        style = FsCalendarTheme.MonoBadge,
                        color = FsCalendarTheme.TextPrimary
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = FsCalendarTheme.BgObsidian,
                        border = BorderStroke(1.dp, FsCalendarTheme.GridBorder)
                    ) {
                        Text(
                            text = "☀️ Doha 27°C • Clear",
                            style = FsCalendarTheme.MonoTime,
                            color = FsCalendarTheme.ForgeAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Dual-Timezone Layover Strip when flight/layover is active
                if (layoverSnapshot != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(FsCalendarTheme.BgObsidian)
                            .border(1.dp, FsCalendarTheme.SentinelCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "🇶🇦 ${layoverSnapshot.baseIata} ${layoverSnapshot.baseTimeFormatted}  ⇄  ${layoverSnapshot.destFlag} ${layoverSnapshot.destIata} ${layoverSnapshot.destTimeFormatted}",
                            style = FsCalendarTheme.MonoBadge,
                            color = FsCalendarTheme.SentinelCyan
                        )
                        Text(
                            text = if (layoverSnapshot.isGoodTimeToCallNow) "🟢 Call Now" else layoverSnapshot.bestCallWindowLabel,
                            style = FsCalendarTheme.MonoTime,
                            color = if (layoverSnapshot.isGoodTimeToCallNow) FsCalendarTheme.EmeraldPulse else FsCalendarTheme.TextSecondary
                        )
                    }
                }

                // Free-Time Gap Pills
                if (freeGaps.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        freeGaps.forEach { gap ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = FsCalendarTheme.EmeraldPulse.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, FsCalendarTheme.EmeraldPulse.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "⚡ ${gap.durationLabel} (${gap.startLabel}–${gap.endLabel})",
                                    style = FsCalendarTheme.MonoTime,
                                    color = FsCalendarTheme.EmeraldPulse,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // All-Day Strip
                if (allDayEvents.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allDayEvents.forEach { ev ->
                            val acc = FsCalendarTheme.accentForCategory(ev.category)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = acc.copy(alpha = 0.2f),
                                border = BorderStroke(1.dp, acc),
                                modifier = Modifier.clickable { onEventClick(ev) }
                            ) {
                                Text(
                                    text = "${ev.emojiPrefix} ${ev.title}",
                                    color = FsCalendarTheme.TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Precision 24-Hour Vertical Timeline
        val scrollState = rememberScrollState(initial = 450)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.width(54.dp)) {
                    for (h in 0..23) {
                        Box(
                            modifier = Modifier
                                .height(hourHeight)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            Text(
                                text = String.format(Locale.US, "%02d:00", h),
                                style = FsCalendarTheme.MonoTime,
                                color = FsCalendarTheme.TextSecondary,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(hourHeight * 24)
                        .border(0.5.dp, FsCalendarTheme.GridBorder)
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        for (h in 0..23) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(hourHeight)
                                    .border(0.25.dp, FsCalendarTheme.GridBorder)
                                    .clickable { onQuickCreateAtHour(selectedDate, h) }
                            )
                        }
                    }

                    timedEvents.forEach { ev ->
                        val startZ = Instant.ofEpochMilli(ev.startMillis).atZone(zone)
                        val startMin = startZ.hour * 60 + startZ.minute
                        val durMin = ((ev.endMillis - ev.startMillis) / 60_000L).toInt().coerceIn(30, 1440 - startMin)
                        val topDp = hourHeight * (startMin / 60f)
                        val blockHeight = (hourHeight * (durMin / 60f)).coerceAtLeast(36.dp)
                        val acc = FsCalendarTheme.accentForCategory(ev.category)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = topDp)
                                .height(blockHeight)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(acc.copy(alpha = 0.22f))
                                .border(1.dp, acc, RoundedCornerShape(10.dp))
                                .clickable { onEventClick(ev) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Column {
                                Text(
                                    text = "${ev.emojiPrefix} ${ev.title}",
                                    color = FsCalendarTheme.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${startZ.format(timeFmt)}–${Instant.ofEpochMilli(ev.endMillis).atZone(zone).format(timeFmt)}" +
                                        if (ev.location.isNotBlank()) " • ${ev.location}" else "",
                                    style = FsCalendarTheme.MonoTime,
                                    color = FsCalendarTheme.TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    if (selectedDate == today) {
                        val lineY = hourHeight * ((nowTime.hour * 60 + nowTime.minute) / 60f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = lineY),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(FsCalendarTheme.CrimsonSignal)
                            )
                            HorizontalDivider(
                                color = FsCalendarTheme.CrimsonSignal,
                                thickness = 1.5.dp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AgendaView(
    events: List<FsEventEntity>,
    zone: ZoneId,
    layoverSnapshot: LayoverClockSnapshot?,
    soloParentAlerts: List<SoloParentAlert>,
    mutualFreeWindows: List<MutualFreeWindow>,
    onEventClick: (FsEventEntity) -> Unit
) {
    val grouped = remember(events) {
        events.groupBy { FsCalendarTheme.localDateOf(it.startMillis, zone) }.toSortedMap()
    }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEE, dd MMM yyyy", Locale.US) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Active Layover HUD Card
        if (layoverSnapshot != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = FsCalendarTheme.CardSurface,
                    border = BorderStroke(1.dp, FsCalendarTheme.SentinelCyan.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("DUAL-TIMEZONE LAYOVER HUD", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.SentinelCyan)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("🇶🇦 ${layoverSnapshot.baseIata}", style = FsCalendarTheme.MonoTime, color = FsCalendarTheme.TextSecondary)
                                Text(layoverSnapshot.baseTimeFormatted, style = FsCalendarTheme.MonoClock, color = FsCalendarTheme.TextPrimary)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${layoverSnapshot.destFlag} ${layoverSnapshot.destIata} (${layoverSnapshot.destCity})", style = FsCalendarTheme.MonoTime, color = FsCalendarTheme.SentinelCyan)
                                Text(layoverSnapshot.destTimeFormatted, style = FsCalendarTheme.MonoClock, color = FsCalendarTheme.SentinelCyan)
                            }
                        }
                        Text(
                            text = if (layoverSnapshot.isGoodTimeToCallNow) "🟢 Best Window to Call: Open Now (${layoverSnapshot.bestCallWindowLabel})"
                            else "Best Window to Call: ${layoverSnapshot.bestCallWindowLabel}",
                            style = FsCalendarTheme.MonoTime,
                            color = if (layoverSnapshot.isGoodTimeToCallNow) FsCalendarTheme.EmeraldPulse else FsCalendarTheme.TextSecondary
                        )
                    }
                }
            }
        }

        // Mutual Free Window Banner
        if (mutualFreeWindows.isNotEmpty()) {
            item {
                val top = mutualFreeWindows.first()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = FsCalendarTheme.EmeraldPulse.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, FsCalendarTheme.EmeraldPulse.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(top.badge, fontSize = 20.sp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("MUTUAL FREE WINDOW", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.EmeraldPulse)
                            Text(top.rangeLabel, color = FsCalendarTheme.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Text(top.summary, color = FsCalendarTheme.TextSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Solo-Parent Coverage Overlay
        if (soloParentAlerts.isNotEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = FsCalendarTheme.ForgeAmber.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, FsCalendarTheme.ForgeAmber.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("🟡👨‍👧 SOLO-PARENT COVERAGE FLAGS (${soloParentAlerts.size})", style = FsCalendarTheme.MonoBadge, color = FsCalendarTheme.ForgeAmber)
                        soloParentAlerts.take(3).forEach { alert ->
                            Text(
                                text = "${alert.dateFormatted} • ${alert.flightTitle} — ${alert.uncoveredLabel}",
                                color = FsCalendarTheme.TextPrimary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        if (grouped.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = FsCalendarTheme.CardSurface,
                    border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("📅", fontSize = 28.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text("Your FS Calendar is clear", color = FsCalendarTheme.TextPrimary, fontWeight = FontWeight.Bold)
                        Text("Tap + to quick-add or Share any screenshot to FS Calendar.", color = FsCalendarTheme.TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        } else {
            grouped.forEach { (date, dayList) ->
                item(key = "hdr_$date") {
                    Text(
                        text = date.format(dateFmt).uppercase(Locale.US),
                        style = FsCalendarTheme.MonoBadge,
                        color = FsCalendarTheme.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                items(dayList, key = { it.id }) { ev ->
                    val acc = FsCalendarTheme.accentForCategory(ev.category)
                    val timeStr = if (ev.isAllDay) "ALL DAY" else {
                        "${Instant.ofEpochMilli(ev.startMillis).atZone(zone).format(timeFmt)} – ${Instant.ofEpochMilli(ev.endMillis).atZone(zone).format(timeFmt)}"
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = FsCalendarTheme.CardSurface,
                        border = BorderStroke(1.dp, FsCalendarTheme.GridBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEventClick(ev) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(FsCalendarTheme.BgObsidian)
                                    .border(1.dp, acc.copy(alpha = 0.6f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(ev.emojiPrefix, fontSize = 17.sp)
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(ev.category, style = FsCalendarTheme.MonoTime, color = acc)
                                    Text("•", color = FsCalendarTheme.SlateMuted, fontSize = 10.sp)
                                    Text(timeStr, style = FsCalendarTheme.MonoTime, color = FsCalendarTheme.TextSecondary)
                                    if (ev.calendarEventId != null) {
                                        Text("🟢", fontSize = 9.sp)
                                    }
                                }
                                Text(
                                    text = ev.title,
                                    color = FsCalendarTheme.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (ev.location.isNotBlank()) {
                                    Text(ev.location, color = FsCalendarTheme.TextSecondary, fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(72.dp)) }
    }
}
