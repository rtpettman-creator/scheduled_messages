package org.fossify.messages.autoreply

import android.app.TimePickerDialog
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.folders.FolderRules
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.AutoReply
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.DAY_NAMES
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.SwitchRow
import org.fossify.messages.scheduled.ui.theme.AppTheme

/** Rules that reply automatically to matching texts, optionally only at certain times. */
class AutoRepliesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                var editing by remember { mutableStateOf<AutoReply?>(null) }
                val r = editing
                if (r == null) {
                    AutoReplyListScreen(onBack = ::finish, onOpen = { editing = it })
                } else {
                    BackHandler { editing = null }
                    AutoReplyEditScreen(r, onDone = { editing = null })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoReplyListScreen(onBack: () -> Unit, onOpen: (AutoReply) -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val rules by dao.autoRepliesFlow().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()

    fun move(index: Int, by: Int) = scope.launch(Dispatchers.IO) {
        val list = rules.toMutableList()
        val target = index + by
        if (target !in list.indices) return@launch
        list.add(target, list.removeAt(index))
        list.forEachIndexed { i, r -> dao.upsertAutoReply(r.copy(position = i)) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Auto-replies") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onOpen(AutoReply()) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New auto-reply") },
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
                    "Auto-replies",
                    "Reply automatically when a text matches. Checked top to bottom; the first match replies. " +
                        "Group texts, short codes and business senders never get an auto-reply.",
                )
            }
            if (rules.isEmpty()) {
                item {
                    EmptyState(
                        "No auto-replies yet",
                        "Example: any text, weekdays 10 PM–7 AM → \"Hi {first_name}, I'll reply in the morning.\"",
                    )
                }
            }
            itemsIndexed(rules, key = { _, r -> r.id }) { i, r ->
                AppCard(onClick = { onOpen(r) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.name.ifBlank { AutoReplies.describeMatch(r) }, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${AutoReplies.describeMatch(r)} · ${AutoReplies.describeWhen(r)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                r.reply,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Switch(checked = r.enabled, onCheckedChange = { on ->
                                scope.launch(Dispatchers.IO) { dao.upsertAutoReply(r.copy(enabled = on)) }
                            })
                            Row {
                                IconButton(onClick = { move(i, -1) }, enabled = i > 0) {
                                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Higher priority")
                                }
                                IconButton(onClick = { move(i, 1) }, enabled = i < rules.lastIndex) {
                                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Lower priority")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val MATCH_KINDS = listOf(
    AutoReplies.MATCH_ANY to "Any text (away message)",
    AutoReplies.MATCH_CONTAINS to "Text contains a word or phrase",
    AutoReplies.MATCH_REGEX to "Text matches a regular expression",
)

private val COOLDOWNS = listOf(15 to "15 minutes", 60 to "1 hour", 240 to "4 hours", 1440 to "1 day")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoReplyEditScreen(rule: AutoReply, onDone: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    var r by remember { mutableStateOf(rule) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val regexError = r.matchKind == AutoReplies.MATCH_REGEX && r.pattern.isNotBlank() && FolderRules.compile(r.pattern) == null
    val allDay = r.startMinute < 0

    fun pickTime(initial: Int, onPicked: (Int) -> Unit) {
        val start = if (initial >= 0) initial else 22 * 60
        TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, start / 60, start % 60, DateFormat.is24HourFormat(context)).show()
    }

    fun save() {
        error = when {
            r.matchKind != AutoReplies.MATCH_ANY && r.pattern.isBlank() -> "Enter what to look for"
            regexError -> "That isn't a valid pattern"
            r.daysMask and 0b1111111 == 0 -> "Pick at least one day"
            !allDay && r.startMinute == r.endMinute -> "Start and end time can't be the same"
            r.reply.isBlank() -> "Write the reply"
            else -> null
        }
        if (error != null) return
        scope.launch {
            withContext(Dispatchers.IO) {
                val position = if (r.id == 0L) dao.maxAutoReplyPosition() + 1 else r.position
                dao.upsertAutoReply(r.copy(name = r.name.trim(), pattern = r.pattern.trim(), position = position))
            }
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (rule.id == 0L) "New auto-reply" else "Edit auto-reply") },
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
            OutlinedTextField(
                value = r.name,
                onValueChange = { r = r.copy(name = it) },
                label = { Text("Name (optional)") },
                placeholder = { Text("After hours") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Column {
                SectionLabel("Reply when")
                MATCH_KINDS.forEach { (kind, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = r.matchKind == kind, onClick = { r = r.copy(matchKind = kind); error = null }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = r.matchKind == kind, onClick = { r = r.copy(matchKind = kind); error = null })
                        Text(label)
                    }
                }
                if (r.matchKind != AutoReplies.MATCH_ANY) {
                    OutlinedTextField(
                        value = r.pattern,
                        onValueChange = { r = r.copy(pattern = it); error = null },
                        label = { Text(if (r.matchKind == AutoReplies.MATCH_REGEX) "Regular expression" else "Word or phrase") },
                        placeholder = {
                            Text(if (r.matchKind == AutoReplies.MATCH_REGEX) """reschedule|cancel(led)?""" else "appointment")
                        },
                        isError = regexError,
                        supportingText = {
                            Text(if (regexError) "That isn't a valid pattern" else "Not case-sensitive. Matches anywhere in the text.")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Only on")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DAY_NAMES.forEachIndexed { i, name ->
                        val on = r.daysMask and (1 shl i) != 0
                        Surface(
                            onClick = { r = r.copy(daysMask = r.daysMask xor (1 shl i)); error = null },
                            shape = CircleShape,
                            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            border = if (on) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .size(44.dp)
                                .semantics {
                                    contentDescription = name
                                    selected = on
                                },
                        ) {
                            Box(contentAlignment = Alignment.Center) { Text(name.take(1), fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
                AppCard {
                    SwitchRow("All day", "Off = only between the times below", allDay) { on ->
                        r = if (on) r.copy(startMinute = -1, endMinute = -1) else r.copy(startMinute = 22 * 60, endMinute = 7 * 60)
                    }
                    if (!allDay) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { pickTime(r.startMinute) { r = r.copy(startMinute = it); error = null } }) {
                                Text("From ${AutoReplies.clock(r.startMinute)}")
                            }
                            OutlinedButton(onClick = { pickTime(r.endMinute) { r = r.copy(endMinute = it); error = null } }) {
                                Text("To ${AutoReplies.clock(r.endMinute)}")
                            }
                        }
                        if (r.endMinute < r.startMinute) {
                            Text(
                                "Runs overnight, ending the next morning.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = r.reply,
                onValueChange = { r = r.copy(reply = it); error = null },
                label = { Text("Reply") },
                placeholder = { Text("Hi {first_name}, I'm away right now and will reply soon.") },
                supportingText = { Text("{first_name}, {last_name} and {name} are filled from the sender's contact.") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            )

            Column {
                SectionLabel("Reply to the same person at most once every")
                COOLDOWNS.forEach { (minutes, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = r.cooldownMinutes == minutes, onClick = { r = r.copy(cooldownMinutes = minutes) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = r.cooldownMinutes == minutes, onClick = { r = r.copy(cooldownMinutes = minutes) })
                        Text(label)
                    }
                }
            }

            AppCard {
                SwitchRow("Contacts only", "Don't auto-reply to numbers that aren't in your contacts", r.contactsOnly) {
                    r = r.copy(contactsOnly = it)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow("On", "Turn off to pause this auto-reply", r.enabled) { r = r.copy(enabled = it) }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (rule.id != 0L) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete auto-reply", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this auto-reply?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.deleteAutoReply(rule.id) }
                        onDone()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
