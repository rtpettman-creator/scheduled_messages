package org.fossify.messages.scheduled.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import org.fossify.messages.scheduled.data.Schedule
import org.fossify.messages.scheduled.work.Outgoing
import org.fossify.messages.scheduled.work.Schedules
import org.fossify.messages.scheduled.work.SmsSender
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

@Composable
fun SchedulesScreen(vm: AppViewModel, onOpen: (Long) -> Unit) {
    val schedules by vm.schedules.collectAsStateWithLifecycle()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val sourceNames = sources.associate { it.id to it.name }
    val groupsById = groups.associateBy { it.id }
    val next = schedules
        .filter { it.enabled }
        .mapNotNull { s -> Schedules.nextTrigger(s)?.let { s to it } }
        .minByOrNull { it.second }

    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onOpen(0L) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New schedule") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                ScreenHeader("Schedules", "${schedules.size} schedules · ${schedules.count { it.enabled }} active")
            }
            item { SetupBanner() }
            if (next != null) {
                item {
                    val (s, at) = next
                    val group = s.groupId?.let { groupsById[it] }
                    Surface(
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("NEXT SEND", style = MaterialTheme.typography.labelMedium)
                            Text(
                                dateTimeLabel(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${s.name} → " + (group?.let { "${it.name} · ${it.count} numbers" } ?: "per-person list"),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
            if (schedules.isEmpty()) {
                item {
                    EmptyState(
                        "No schedules yet",
                        "Add a message source and a recipient group first, then create a schedule here.",
                    )
                }
            }
            items(schedules, key = { it.id }) { s ->
                val group = s.groupId?.let { groupsById[it] }
                AppCard(onClick = { onOpen(s.id) }) {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            IconText(Icons.Outlined.Schedule, whenLabel(s))
                            IconText(
                                Icons.Outlined.ChatBubbleOutline,
                                "${s.sourceId?.let { sourceNames[it] } ?: "No source"} → " +
                                    (group?.let { "${it.name} (${it.count})" } ?: "per-person list"),
                            )
                            StatusLine(s.lastStatus, s.lastOk)
                        }
                        Switch(checked = s.enabled, onCheckedChange = { vm.setEnabled(s, it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun IconText(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun validate(s: Schedule): String? = when {
    s.name.isBlank() -> "Give the schedule a name"
    s.sourceId == null -> "Choose a message source"
    s.daysMask == 0 -> "Pick at least one day"
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleEditScreen(vm: AppViewModel, id: Long, onDone: () -> Unit) {
    var draft by remember { mutableStateOf<Schedule?>(null) }
    LaunchedEffect(id) { draft = vm.loadSchedule(id) ?: Schedule() }
    val sources by vm.sources.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var preview by remember { mutableStateOf<String?>(null) }
    var previewItems by remember { mutableStateOf<List<Outgoing>?>(null) }
    var previewStatus by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var fetching by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    fun toast(message: String) { scope.launch { snackbar.showSnackbar(message) } }

    val s = draft

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(if (id == 0L) "New schedule" else "Edit schedule") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    Button(
                        onClick = {
                            if (s != null) {
                                val problem = validate(s)
                                if (problem != null) {
                                    error = problem
                                    toast(problem)
                                } else {
                                    vm.saveSchedule(s) { onDone() }
                                }
                            }
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text("Save") }
                },
            )
        },
    ) { padding ->
        if (s == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            val source = sources.firstOrNull { it.id == s.sourceId }
            val group = groups.firstOrNull { it.id == s.groupId }
            Column(
                Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium) }

                OutlinedTextField(
                    value = s.name,
                    onValueChange = { draft = s.copy(name = it); error = null },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Message source")
                    PickerRow(
                        icon = Icons.Outlined.ChatBubbleOutline,
                        title = source?.name ?: "Choose a source",
                        subtitle = source?.let { "fn=${it.fn}" } ?: "${sources.size} available",
                        options = sources,
                        label = { it.name },
                        emptyText = "Add a source on the Sources tab first",
                    ) {
                        draft = s.copy(sourceId = it.id)
                        preview = null
                        previewItems = null
                        previewStatus = null
                    }
                    if (source != null) {
                        AppCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Latest message", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                TextButton(
                                    enabled = !fetching,
                                    onClick = {
                                        fetching = true
                                        scope.launch {
                                            val r = vm.testFetch(source)
                                            preview = r.message
                                            previewItems = if (r.perPerson) r.items else null
                                            previewStatus = (if (r.perPerson) "${r.status} · ${r.items.size} per-person message(s)" else r.status) to r.ok
                                            fetching = false
                                        }
                                    },
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (fetching) "Fetching…" else "Fetch now")
                                }
                            }
                            val items = previewItems
                            if (items != null) {
                                OutgoingPreview(items)
                            } else {
                                MessageBox(
                                    when {
                                        preview == null -> "Tap Fetch now to preview what the sheet returns"
                                        preview!!.isEmpty() -> "(blank — this week would be skipped)"
                                        else -> preview!!
                                    }
                                )
                            }
                            previewStatus?.let { (text, ok) ->
                                val segments = if (items != null) 0 else preview?.let { SmsSender.segments(it) } ?: 0
                                StatusLine(if (segments > 0) "$text · $segments SMS segment(s)" else text, ok)
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Send to")
                    PickerRow(
                        icon = Icons.Outlined.Group,
                        title = group?.name ?: "No group",
                        subtitle = group?.let { "${it.count} numbers" }
                            ?: "For sources that send each person their own text",
                        options = listOf(null) + groups,
                        label = { g -> g?.let { "${it.name} (${it.count})" } ?: "No group (per-person source)" },
                        emptyText = "",
                    ) { g -> draft = s.copy(groupId = g?.id) }
                    if (group != null) {
                        AppCard {
                            SwitchRow(
                                "Send as a group text",
                                if (s.sendAsGroup) "One group conversation · replies go to everyone · uses MMS"
                                else "Each number gets its own separate text",
                                s.sendAsGroup,
                            ) { draft = s.copy(sendAsGroup = it) }
                        }
                    }
                    if (group == null) {
                        Text(
                            "Use No group for sources like member reminders, where the sheet says who gets each text. " +
                                "Sources that return one message need a group.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Repeats every week on")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        DAY_NAMES.forEachIndexed { i, name ->
                            val on = s.daysMask and (1 shl i) != 0
                            Surface(
                                onClick = { draft = s.copy(daysMask = s.daysMask xor (1 shl i)); error = null },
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
                                Box(contentAlignment = Alignment.Center) {
                                    Text(name.take(1), fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Send time")
                    AppCard(onClick = { showTime = true }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(timeLabel(s.hour, s.minute), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text("Phone time zone", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Tag sent texts")
                    OutlinedTextField(
                        value = s.tag,
                        onValueChange = { draft = s.copy(tag = it.removePrefix("#")) },
                        placeholder = { Text("e.g. youth protection") },
                        prefix = { Text("#") },
                        supportingText = {
                            Text(
                                "Every text this schedule sends gets this tag, so you can find them under ⋮ → Tags " +
                                    "or by typing #tag in search, and delete them together. Leave blank for none."
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                AppCard {
                    SwitchRow("Skip if the message is blank", "Leave the sheet cell empty to skip a week", s.skipIfBlank) {
                        draft = s.copy(skipIfBlank = it)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SwitchRow("Retry if offline", "Waits for a connection, up to 2 hours", s.retryOffline) {
                        draft = s.copy(retryOffline = it)
                    }
                }

                val upcoming = Schedules.upcoming(s, 3)
                if (upcoming.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionLabel("Upcoming")
                        AppCard {
                            upcoming.forEach { at ->
                                Text(dateTimeLabel(at), fontFamily = Mono, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        val problem = validate(s)
                        if (problem != null) {
                            error = problem
                            toast(problem)
                        } else {
                            vm.saveSchedule(s) { saved ->
                                draft = saved
                                vm.sendTestNow(saved)
                                toast("Test started")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Send test now")
                }
                Text(
                    "Saves, fetches the message, and texts it to this group right away",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (s.id != 0L) TestStatus(vm, s.id)

                if (s.id != 0L) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete schedule")
                    }
                }
            }

            if (showTime) {
                val state = rememberTimePickerState(initialHour = s.hour, initialMinute = s.minute, is24Hour = false)
                AlertDialog(
                    onDismissRequest = { showTime = false },
                    confirmButton = {
                        TextButton(onClick = {
                            draft = s.copy(hour = state.hour, minute = state.minute)
                            showTime = false
                        }) { Text("OK") }
                    },
                    dismissButton = { TextButton(onClick = { showTime = false }) { Text("Cancel") } },
                    text = { TimePicker(state = state) },
                )
            }

            if (confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Delete schedule?") },
                    text = { Text("\"${s.name}\" will stop sending. This can't be undone.") },
                    confirmButton = {
                        TextButton(onClick = { confirmDelete = false; vm.deleteSchedule(s.id, onDone) }) { Text("Delete") }
                    },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                )
            }
        }
    }
}

/** Live progress of "Send test now", then the result the worker recorded. */
@Composable
private fun TestStatus(vm: AppViewModel, id: Long) {
    val work by remember(id) { vm.testWork(id) }.collectAsStateWithLifecycle(emptyList())
    val live by remember(id) { vm.scheduleFlow(id) }.collectAsStateWithLifecycle(null)
    val state = work.firstOrNull()?.state

    val busy = when (state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> "Starting… (waits here if there's no internet connection)"
        WorkInfo.State.RUNNING -> "Fetching the message and sending texts…"
        else -> null
    }
    if (busy != null) {
        AppCard {
            Text(busy, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    } else if (live?.lastStatus != null) {
        AppCard {
            SectionLabel("Last result")
            StatusLine(live?.lastStatus, live?.lastOk ?: false)
        }
    }
}
