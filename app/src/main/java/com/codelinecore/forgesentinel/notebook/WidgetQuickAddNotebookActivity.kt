package com.codelinecore.forgesentinel.notebook

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Translucent floating Quick-Note overlay launched directly from the FS Notebook widget's "+ Note" button.
 * Lets the user type a note, pin it, or add a quick reminder right over the home screen
 * without ever opening the main Forge Sentinel app.
 */
class WidgetQuickAddNotebookActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QuickAddNotebookOverlay(
                onDismiss = { finish() },
                onSave = { title, body, isPinned, reminderMinutesFromNow ->
                    val appCtx = applicationContext
                    val now = System.currentTimeMillis()
                    val triggerMs = reminderMinutesFromNow?.let { now + it * 60_000L }
                    val entry = NotebookEntryEntity(
                        title = title.trim().ifBlank { body.trim().take(36).ifBlank { "Quick Note" } },
                        body = body.trim(),
                        isPinned = isPinned,
                        triggerAtMillis = triggerMs,
                        createdAtMillis = now,
                        updatedAtMillis = now
                    )
                    NotebookDatabase.getInstance(appCtx).entryDao().upsert(entry)
                    runCatching { FsNotebookWidget().updateAll(appCtx) }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(appCtx, "Note saved to FS Notebook", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            )
        }
    }
}

@Composable
private fun QuickAddNotebookOverlay(
    onDismiss: () -> Unit,
    onSave: suspend (title: String, body: String, isPinned: Boolean, reminderMinutes: Int?) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var isPinned by rememberSaveable { mutableStateOf(true) }
    var reminderMin by rememberSaveable { mutableStateOf<Int?>(null) }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0xFFFF6200),
        unfocusedBorderColor = Color(0xFF2A313D),
        focusedTextColor = Color(0xFFF5F7FA),
        unfocusedTextColor = Color(0xFFF5F7FA),
        focusedLabelColor = Color(0xFFFF6200),
        unfocusedLabelColor = Color(0xFF94A3B8),
        cursorColor = Color(0xFFFF6200)
    )

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable { onDismiss() }
        )
        Box(
            modifier = Modifier.fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xFF14181F),
                border = BorderStroke(1.dp, Color(0xFF2A313D))
            ) {
                Column {
                    // The action row is measured first so it stays above the IME even on short screens.
                    Column(
                        modifier = Modifier.weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(start = 18.dp, top = 16.dp, end = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "FS NOTEBOOK • QUICK NOTE",
                            color = Color(0xFFFF6B00),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp
                        )

                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Title") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                        )

                        OutlinedTextField(
                            value = body,
                            onValueChange = { body = it },
                            label = { Text("Note details…") },
                            minLines = 2,
                            maxLines = 5,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Quick reminder presets
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(null to "No Reminder", 30 to "In 30m", 60 to "In 1h", 180 to "In 3h", 1440 to "Tomorrow").forEach { (mins, label) ->
                                val active = reminderMin == mins
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (active) Color(0xFFFF6B00).copy(alpha = 0.22f) else Color(0xFF14181F),
                                    border = BorderStroke(1.dp, if (active) Color(0xFFFF6B00) else Color(0xFF283140)),
                                    modifier = Modifier.clickable { reminderMin = mins }
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) Color(0xFFFF6B00) else Color(0xFF8B93A4),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Pin to Widget", color = Color(0xFFF5F7FA), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Switch(
                                checked = isPinned,
                                onCheckedChange = { isPinned = it },
                                colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFFFF6B00))
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel", color = Color(0xFF8B93A4))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (title.isNotBlank() || body.isNotBlank()) {
                                    scope.launch(Dispatchers.IO) {
                                        onSave(title, body, isPinned, reminderMin)
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6B00))
                        ) {
                            Text("Save Note", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
