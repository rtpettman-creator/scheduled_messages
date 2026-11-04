package org.fossify.messages.reminders

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Reminder
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.theme.AppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Reply reminders and to-dos. Opened with [newForConversation] to go straight to a new reminder. */
class RemindersActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val threadId = intent.getLongExtra(EXTRA_THREAD_ID, -1L).takeIf { it >= 0 }
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val directToEditor = threadId != null

        setContent {
            AppTheme {
                var editing by remember {
                    mutableStateOf(if (directToEditor) Reminder(threadId = threadId, title = title) else null)
                }
                val r = editing
                if (r == null) {
                    ReminderListScreen(
                        onBack = ::finish,
                        onOpen = { editing = it },
                        onNew = { editing = Reminder() },
                    )
                } else {
                    val done = { if (directToEditor) finish() else editing = null }
                    BackHandler(onBack = done)
                    ReminderEditScreen(r, onDone = done)
                }
            }
        }
    }

    companion object {
        private const val EXTRA_THREAD_ID = "threadId"
        private const val EXTRA_TITLE = "title"

        fun newForConversation(context: Context, threadId: Long, title: String) =
            Intent(context, RemindersActivity::class.java)
                .putExtra(EXTRA_THREAD_ID, threadId)
                .putExtra(EXTRA_TITLE, title)
    }
}

private fun headline(r: Reminder) = if (r.threadId != null) "Reply to ${r.title}" else r.title

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderListScreen(onBack: () -> Unit, onOpen: (Reminder) -> Unit, onNew: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val reminders by dao.remindersFlow().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val upcoming = reminders.filter { !it.done }
    val done = reminders.filter { it.done }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reminders") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New to-do") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                ScreenHeader(
                    "Reminders",
                    "To be reminded to reply, open a conversation and choose ⋮ → Remind me, " +
                        "or long-press it in the list.",
                )
            }
            if (upcoming.isEmpty()) {
                item { EmptyState("Nothing coming up", "Reminders and to-dos you set will show here until they're done.") }
            }
            items(upcoming, key = { it.id }) { r ->
                AppCard(onClick = { onOpen(r) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(headline(r), style = MaterialTheme.typography.titleSmall)
                            Text(
                                Reminders.label(r.at),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (r.at < System.currentTimeMillis()) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary,
                            )
                            if (r.note.isNotBlank()) {
                                Text(r.note, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        IconButton(onClick = { scope.launch(Dispatchers.IO) { Reminders.markDone(context, r.id) } }) {
                            Icon(Icons.Filled.Check, contentDescription = "Mark done")
                        }
                    }
                }
            }
            if (done.isNotEmpty()) {
                item {
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Done", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch(Dispatchers.IO) { dao.clearDoneReminders() } }) { Text("Clear") }
                    }
                }
                items(done, key = { it.id }) { r ->
                    AppCard(onClick = { onOpen(r) }) {
                        Text(
                            headline(r),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderEditScreen(reminder: Reminder, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isConversation = reminder.threadId != null
    val quick = remember { Reminders.quickTimes() }
    var title by remember { mutableStateOf(reminder.title) }
    var note by remember { mutableStateOf(reminder.note) }
    // Index into quick picks, or -1 for a custom time held in [custom].
    var picked by remember { mutableStateOf(if (reminder.id == 0L) 0 else -1) }
    var custom by remember { mutableStateOf(reminder.at.takeIf { it > 0 }) }
    var error by remember { mutableStateOf<String?>(null) }

    val at: Long? = if (picked >= 0) quick[picked].second.toInstant().toEpochMilli() else custom

    fun pickDateTime() {
        val start = custom?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) } ?: ZonedDateTime.now().plusHours(1)
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min ->
                custom = LocalDate.of(y, m + 1, d).atTime(LocalTime.of(h, min)).atZone(ZoneId.systemDefault())
                    .toInstant().toEpochMilli()
                picked = -1
                error = null
            }, start.hour, start.minute, DateFormat.is24HourFormat(context)).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).apply {
            datePicker.minDate = System.currentTimeMillis() - 1000
        }.show()
    }

    fun save() {
        error = when {
            !isConversation && title.isBlank() -> "Say what to do"
            at == null -> "Pick when to be reminded"
            at < System.currentTimeMillis() -> "That time has already passed"
            else -> null
        }
        if (error != null || at == null) return
        scope.launch {
            withContext(Dispatchers.IO) {
                Reminders.save(context, reminder.copy(title = title.trim(), note = note.trim(), at = at, done = false))
            }
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (reminder.id == 0L) (if (isConversation) "Remind me" else "New to-do") else "Edit reminder") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = { Button(onClick = ::save, modifier = Modifier.padding(end = 8.dp)) { Text("Save") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (isConversation) {
                Text("Reply to ${reminder.title}", style = MaterialTheme.typography.titleLarge)
            } else {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("To-do") },
                    placeholder = { Text("Call the building scheduler") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note (optional)") },
                placeholder = { Text(if (isConversation) "Send him the Zoom link" else "Details") },
                modifier = Modifier.fillMaxWidth(),
            )

            Column {
                SectionLabel("Remind me")
                quick.forEachIndexed { i, (label, time) ->
                    TimeOption(label, Reminders.label(time.toInstant().toEpochMilli()), picked == i) { picked = i; error = null }
                }
                TimeOption(
                    "Pick a date & time…",
                    custom?.let { Reminders.label(it) },
                    picked == -1,
                ) { pickDateTime() }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (reminder.id != 0L) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!reminder.done) {
                        TextButton(onClick = {
                            scope.launch { withContext(Dispatchers.IO) { Reminders.markDone(context, reminder.id) }; onDone() }
                        }) { Text("Mark done") }
                    }
                    TextButton(onClick = {
                        scope.launch { withContext(Dispatchers.IO) { Reminders.delete(context, reminder.id) }; onDone() }
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
private fun TimeOption(label: String, detail: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
