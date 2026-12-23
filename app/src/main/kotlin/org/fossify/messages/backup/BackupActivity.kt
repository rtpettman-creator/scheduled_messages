package org.fossify.messages.backup

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.scheduled.data.ConfigBackup
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.StatusLine
import org.fossify.messages.scheduled.ui.theme.AppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Export the app's setup to a JSON file, or replace it from one. */
class BackupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { BackupScreen(onBack = ::finish) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<ConfigBackup?>(null) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            status = try {
                val summary = withContext(Dispatchers.IO) {
                    val (text, summary) = ConfigTransfer.export(context)
                    context.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text) }
                    summary
                }
                "Exported $summary." to true
            } catch (e: Exception) {
                "Export failed: ${e.message ?: e.javaClass.simpleName}" to false
            }
            busy = false
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                pending = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                    ConfigTransfer.parse(text)
                }
            } catch (e: Exception) {
                status = (e.message ?: "Couldn't read that file") to false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Backup & restore") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader(
                "Backup & restore",
                "Save your setup to a file to keep a copy or move it to another phone.",
            )

            AppCard {
                Text("What's in the file", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Schedules, sources, recipient groups, folders and rules, which conversations are in which folder, " +
                        "templates and saved values, auto-replies, Home and your places, tags, quick filters, pinned and " +
                        "renamed conversations, group pictures, the daily summary and email settings, and the app's settings.\n\n" +
                        "Not included: your text messages (use Settings → Export messages), the Activity log, the Sent " +
                        "history, the launcher icon colour and app lock.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "The file contains your Apps Script tokens, email token and Google key. Keep it somewhere private.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = { exporter.launch("scheduled-messages-${LocalDate.now()}.json") },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Export to file") }

            OutlinedButton(
                onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Import from file…") }

            status?.let { (text, ok) -> StatusLine(text, ok) }
        }
    }

    pending?.let { backup ->
        val exported = if (backup.exportedAt > 0) {
            Instant.ofEpochMilli(backup.exportedAt).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a"))
        } else {
            "an unknown date"
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Replace your current setup?") },
            text = {
                Text(
                    "This backup is from $exported and has ${ConfigTransfer.summarize(backup)}.\n\n" +
                        "Importing replaces your current setup with the one in the file. " +
                        (if (backup.hasExtras) "" else "This older file has no auto-replies, places, tags or settings, so those are left as they are. ") +
                        "Your texts, Activity log and Sent history are kept."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    busy = true
                    scope.launch {
                        status = try {
                            val summary = withContext(Dispatchers.IO) { ConfigTransfer.import(context, backup) }
                            "Imported $summary. Schedules are set to run." to true
                        } catch (e: Exception) {
                            "Import failed, nothing was changed: ${e.message ?: e.javaClass.simpleName}" to false
                        }
                        busy = false
                    }
                }) { Text("Replace") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}
