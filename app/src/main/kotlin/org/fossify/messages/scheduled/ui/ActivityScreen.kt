package org.fossify.messages.scheduled.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.fossify.messages.scheduled.data.LogEntry
import org.fossify.messages.scheduled.work.ActivityLog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private sealed interface LogRow {
    data class Day(val label: String) : LogRow
    data class Line(val entry: LogEntry) : LogRow
}

@Composable
fun ActivityScreen(vm: AppViewModel) {
    val logs by vm.logs.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val dayFmt = DateTimeFormatter.ofPattern("EEEE, MMMM d")
    val timeFmt = DateTimeFormatter.ofPattern("h:mm a")

    // Newest first, with a heading whenever the day changes.
    val rows = buildList<LogRow> {
        var lastDay: LocalDate? = null
        logs.forEach { e ->
            val day = Instant.ofEpochMilli(e.at).atZone(zone).toLocalDate()
            if (day != lastDay) {
                add(LogRow.Day(when (day) {
                    today -> "Today"
                    today.minusDays(1) -> "Yesterday"
                    else -> day.format(dayFmt)
                }))
                lastDay = day
            }
            add(LogRow.Line(e))
        }
    }

    Scaffold(contentWindowInsets = WindowInsets.statusBars) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        ScreenHeader("Activity", "Everything the app has done, newest first")
                    }
                    if (logs.isNotEmpty()) {
                        TextButton(onClick = { confirmClear = true }) { Text("Clear") }
                    }
                }
            }
            if (logs.isEmpty()) {
                item {
                    EmptyState(
                        "Nothing yet",
                        "Sends, skips, errors, replies, and schedule changes will show up here.",
                    )
                }
            }
            items(rows) { row ->
                when (row) {
                    is LogRow.Day -> Text(
                        row.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                    )
                    is LogRow.Line -> LogLine(row.entry, Instant.ofEpochMilli(row.entry.at).atZone(zone).format(timeFmt))
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the activity log?") },
            text = { Text("This removes the history only. Schedules keep running.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; vm.clearLog() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LogLine(e: LogEntry, time: String) {
    val (icon, tint) = when (e.level) {
        ActivityLog.OK -> Icons.Outlined.CheckCircle to OkGreen
        ActivityLog.ERROR -> Icons.Outlined.ErrorOutline to WarnOrange
        ActivityLog.REPLY -> Icons.AutoMirrored.Outlined.Reply to MaterialTheme.colorScheme.primary
        else -> Icons.Outlined.Info to MaterialTheme.colorScheme.onSurfaceVariant
    }
    AppCard {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, contentDescription = e.level, tint = tint, modifier = Modifier.size(18.dp).padding(top = 1.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        e.scheduleName.ifBlank { "App" },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(time, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(e.message, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
