package org.fossify.messages.folders

import androidx.compose.runtime.mutableIntStateOf
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Folder
import org.fossify.messages.scheduled.data.FolderRule
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.PickPhone
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.SwitchRow
import org.fossify.messages.scheduled.ui.readPhone
import org.fossify.messages.scheduled.ui.theme.AppTheme

/** Create folders and the rules that file incoming texts into them. */
class FoldersActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                var editing by remember { mutableStateOf<Long?>(null) } // 0 = new folder
                val id = editing
                if (id == null) {
                    FolderListScreen(onBack = ::finish, onOpen = { editing = it })
                } else {
                    BackHandler { editing = null }
                    FolderEditScreen(id, onDone = { editing = null })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderListScreen(onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val folders by dao.foldersFlow().collectAsStateWithLifecycle(emptyList())
    val rules by dao.rulesWithFolderFlow().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var applying by remember { mutableStateOf(false) }

    fun moveRule(index: Int, by: Int) = scope.launch(Dispatchers.IO) {
        val list = rules.toMutableList()
        val target = index + by
        if (target !in list.indices) return@launch
        list.add(target, list.removeAt(index))
        list.forEachIndexed { i, r -> dao.setRulePosition(r.id, i) }
    }

    fun move(index: Int, by: Int) = scope.launch(Dispatchers.IO) {
        val list = folders.toMutableList()
        val target = index + by
        if (target !in list.indices) return@launch
        list.add(target, list.removeAt(index))
        list.forEachIndexed { i, f -> dao.upsertFolder(f.copy(position = i)) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Folders") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onOpen(0L) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New folder") },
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
                    "Folders",
                    "Incoming texts that match a folder's rules move their conversation there. " +
                        "Arrows here set the tab order on the main screen.",
                )
            }
            if (folders.isEmpty()) {
                item {
                    EmptyState(
                        "No folders yet",
                        "Make one like \"Promotions\" with the rule \"Sender is a short code\" to keep marketing texts out of your Inbox.",
                    )
                }
            }
            itemsIndexed(folders, key = { _, f -> f.id }) { i, f ->
                AppCard(onClick = { onOpen(f.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                listOfNotNull(
                                    if (f.notify) null else "Silent",
                                    if (f.markRead) "Marked read" else null,
                                    if (f.autoDeleteDays > 0) "Deletes after ${ageLabel(f.autoDeleteDays)}" else null,
                                ).joinToString(" · ").ifEmpty { "Notifies as usual" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { move(i, -1) }, enabled = i > 0) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                        }
                        IconButton(onClick = { move(i, 1) }, enabled = i < folders.lastIndex) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
                        }
                    }
                }
            }
            if (rules.isNotEmpty()) {
                item {
                    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Rule order", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Checked top to bottom. The first rule that matches gets the text, " +
                                "so put specific rules (like verification codes) above broad ones (like short codes).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                itemsIndexed(rules, key = { _, r -> "rule-${r.id}" }) { i, r ->
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${i + 1}.",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(end = 10.dp),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(ruleText(r.toRule()), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "→ ${r.folderName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = { moveRule(i, -1) }, enabled = i > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Higher priority")
                            }
                            IconButton(onClick = { moveRule(i, 1) }, enabled = i < rules.lastIndex) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Lower priority")
                            }
                        }
                    }
                }
            }
            if (folders.isNotEmpty()) {
                item {
                    OutlinedButton(
                        onClick = {
                            applying = true
                            scope.launch {
                                val moved = withContext(Dispatchers.IO) {
                                    val conversations = context.conversationsDB.getNonArchived()
                                        .filter { !it.isGroupConversation }
                                        .map { Triple(it.threadId, it.phoneNumber, it.snippet) }
                                    FolderRules.applyToExisting(context, conversations)
                                }
                                refreshConversations()
                                applying = false
                                Toast.makeText(context, "Moved $moved conversation(s)", Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = !applying,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text(if (applying) "Sorting…" else "Apply rules to existing conversations") }
                    Text(
                        "Checks each conversation's latest text. Conversations no rule matches stay where they are.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderEditScreen(id: Long, onDone: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf<Folder?>(null) }
    val rules = remember { mutableStateListOf<FolderRule>() }
    val removed = remember { mutableStateListOf<Long>() }
    var adding by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var savedDays by remember { mutableIntStateOf(0) }
    var confirmClean by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(id) {
        withContext(Dispatchers.IO) {
            draft = if (id == 0L) Folder(position = dao.foldersSync().size) else dao.folderSync(id) ?: Folder()
            savedDays = draft?.autoDeleteDays ?: 0
            if (id != 0L) rules.addAll(dao.rulesSync().filter { it.folderId == id })
        }
    }

    fun persist(cleanNow: Boolean) {
        val f = draft ?: return
        scope.launch {
            val deleted = withContext(Dispatchers.IO) {
                val newId = dao.upsertFolder(f.copy(name = f.name.trim()))
                val folderId = if (f.id == 0L) newId else f.id
                removed.forEach { dao.deleteRule(it) }
                // New rules go to the bottom of the priority list; reorder them on the Folders screen.
                var next = dao.maxRulePosition()
                rules.filter { it.id == 0L }.forEach { dao.insertRule(it.copy(folderId = folderId, position = ++next)) }
                if (cleanNow) FolderCleanup.run(context, f.copy(id = folderId)) else 0
            }
            if (deleted > 0) Toast.makeText(context, "Deleted $deleted old text${if (deleted == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
            refreshConversations()
            onDone()
        }
    }

    fun save() {
        val f = draft ?: return
        if (f.name.isBlank()) {
            error = "Give the folder a name"
            return
        }
        // Turning on (or shortening) "delete after": say how many texts that removes right now.
        if (f.autoDeleteDays > 0 && f.id != 0L && f.autoDeleteDays != savedDays) {
            scope.launch {
                val count = withContext(Dispatchers.IO) { FolderCleanup.countOld(context, f.id, f.autoDeleteDays) }
                if (count > 0) confirmClean = count else persist(cleanNow = false)
            }
        } else {
            persist(cleanNow = false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (id == 0L) "New folder" else "Edit folder") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = { Button(onClick = ::save, modifier = Modifier.padding(end = 8.dp)) { Text("Save") } },
            )
        },
    ) { padding ->
        val f = draft ?: return@Scaffold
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
                value = f.name,
                onValueChange = { draft = f.copy(name = it); error = null },
                label = { Text("Folder name") },
                placeholder = { Text("Promotions") },
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            AppCard {
                SwitchRow("Notify me", "Off = texts arrive silently in this folder", f.notify) {
                    draft = f.copy(notify = it)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow("Mark as read", "New texts here won't count as unread", f.markRead) {
                    draft = f.copy(markRead = it)
                }
            }

            Column {
                SectionLabel("Delete texts older than")
                AGE_OPTIONS.forEach { days ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = f.autoDeleteDays == days, onClick = { draft = f.copy(autoDeleteDays = days) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = f.autoDeleteDays == days, onClick = { draft = f.copy(autoDeleteDays = days) })
                        Text(if (days == 0) "Never (keep everything)" else ageLabel(days))
                    }
                }
                if (f.autoDeleteDays > 0) {
                    Text(
                        "Once a day, texts older than ${ageLabel(f.autoDeleteDays)} in this folder's conversations are " +
                            "permanently deleted. Locked texts and drafts are kept.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Move a conversation here when any of these match")
                if (rules.isEmpty()) {
                    Text(
                        "No rules yet. You can still move conversations here by hand: long-press one → ⋮ → Move to folder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                rules.forEach { rule ->
                    AppCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(ruleText(rule), modifier = Modifier.weight(1f))
                            IconButton(onClick = {
                                rules.remove(rule)
                                if (rule.id != 0L) removed.add(rule.id)
                            }) { Icon(Icons.Filled.Close, contentDescription = "Remove rule") }
                        }
                    }
                }
                OutlinedButton(onClick = { adding = true }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text("Add rule", modifier = Modifier.padding(start = 6.dp))
                }
            }

            if (id != 0L) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete folder", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (adding) {
        AddRuleDialog(
            onDismiss = { adding = false },
            onAdd = { rules.add(it); adding = false },
        )
    }

    confirmClean?.let { count ->
        AlertDialog(
            onDismissRequest = { confirmClean = null },
            title = { Text("Delete $count old text${if (count == 1) "" else "s"} now?") },
            text = {
                Text(
                    "$count text${if (count == 1) " is" else "s are"} older than ${ageLabel(draft?.autoDeleteDays ?: 0)} " +
                        "in this folder. They'll be permanently deleted now, and older texts every day after that. " +
                        "This can't be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmClean = null; persist(cleanNow = true) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClean = null }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this folder?") },
            text = { Text("Its conversations go back to the Inbox. No texts are deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.deleteFolder(id) }
                        refreshConversations()
                        onDone()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

private val AGE_OPTIONS = listOf(0, 7, 30, 90, 365)

private fun ageLabel(days: Int): String = when (days) {
    7 -> "1 week"
    30 -> "30 days"
    90 -> "90 days"
    365 -> "1 year"
    else -> "$days days"
}

private val RULE_KINDS = listOf(
    FolderRules.KIND_SHORT_CODE to "Sender is a short code or business name",
    FolderRules.KIND_OTP to "Text is a verification code (OTP)",
    FolderRules.KIND_CONTAINS to "Text contains a word or phrase",
    FolderRules.KIND_REGEX to "Text matches a regular expression",
    FolderRules.KIND_SENDER to "Sender is a specific person or number",
    FolderRules.KIND_NOT_CONTACT to "Sender isn't in my contacts",
)

private val VALUE_KINDS = setOf(FolderRules.KIND_CONTAINS, FolderRules.KIND_SENDER, FolderRules.KIND_REGEX)

/** The contact name for a sender rule's number; null while looking it up or when there isn't one. */
@Composable
private fun contactNameFor(number: String): String? {
    val context = LocalContext.current
    // Keyed on the number, but the old name lingers until the lookup ends, so pair them up.
    val found by produceState<Pair<String, String?>?>(null, number) {
        value = number to withContext(Dispatchers.IO) { FolderRules.contactName(context, number) }
    }
    return found?.takeIf { it.first == number }?.second
}

@Composable
private fun ruleText(rule: FolderRule): String =
    FolderRules.describe(rule, if (rule.kind == FolderRules.KIND_SENDER) contactNameFor(rule.value) else null)

@Composable
private fun AddRuleDialog(onDismiss: () -> Unit, onAdd: (FolderRule) -> Unit) {
    var kind by remember { mutableStateOf(FolderRules.KIND_SHORT_CODE) }
    var value by remember { mutableStateOf("") }
    var sample by remember { mutableStateOf("") }
    val needsValue = kind in VALUE_KINDS
    val isRegex = kind == FolderRules.KIND_REGEX
    val regex = if (isRegex && value.isNotBlank()) FolderRules.compile(value) else null
    val regexError = isRegex && value.isNotBlank() && regex == null
    val context = LocalContext.current
    val isSender = kind == FolderRules.KIND_SENDER
    val senderName = if (isSender) contactNameFor(value.trim()) else null
    val pickPerson = rememberLauncherForActivityResult(PickPhone()) { uri ->
        uri?.let { readPhone(context, it) }?.let { value = it.number.trim() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RULE_KINDS.forEach { (k, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = kind == k, onClick = { kind = k }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = kind == k, onClick = { kind = k })
                        Text(label)
                    }
                }
                if (isSender) {
                    OutlinedButton(
                        onClick = { pickPerson.launch(Unit) },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    ) { Text("Choose from contacts") }
                }
                if (needsValue) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = {
                            Text(
                                when (kind) {
                                    FolderRules.KIND_SENDER -> "Or type a number or sender name"
                                    FolderRules.KIND_REGEX -> "Regular expression"
                                    else -> "Word or phrase"
                                }
                            )
                        },
                        placeholder = {
                            Text(
                                when (kind) {
                                    FolderRules.KIND_SENDER -> "e.g. 72975 or AMAZON"
                                    FolderRules.KIND_REGEX -> """e.g. \d+% off|reply stop"""
                                    else -> "e.g. Reply STOP"
                                }
                            )
                        },
                        isError = regexError,
                        supportingText = when {
                            regexError -> ({ Text("That isn't a valid pattern") })
                            senderName != null -> ({ Text(senderName, color = MaterialTheme.colorScheme.primary) })
                            isRegex -> ({ Text("Not case-sensitive. Matches anywhere in the text.") })
                            else -> null
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
                if (isRegex && regex != null) {
                    OutlinedTextField(
                        value = sample,
                        onValueChange = { sample = it },
                        label = { Text("Try it on a sample text") },
                        supportingText = if (sample.isNotBlank()) {
                            {
                                val hit = regex.find(sample)
                                Text(
                                    if (hit != null) "Matches: \"${hit.value}\"" else "No match",
                                    color = if (hit != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(FolderRule(kind = kind, value = if (needsValue) value.trim() else "")) },
                enabled = (!needsValue || value.isNotBlank()) && !regexError,
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
