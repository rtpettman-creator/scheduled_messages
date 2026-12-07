package org.fossify.messages.scheduled.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.fossify.messages.scheduled.data.Member
import org.fossify.messages.scheduled.data.RecipientGroup

@Composable
fun RecipientsScreen(vm: AppViewModel, onOpen: (Long) -> Unit) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val schedules by vm.schedules.collectAsStateWithLifecycle()

    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onOpen(0L) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New group") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ScreenHeader("Recipients", "Groups of numbers a schedule can text") }
            if (groups.isEmpty()) {
                item { EmptyState("No groups yet", "Create a group and add the phone numbers it should text.") }
            }
            items(groups, key = { it.id }) { g ->
                val used = schedules.count { it.groupId == g.id }
                AppCard(onClick = { onOpen(g.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Initials(initialsOf(g.name), AvatarTints[(g.id % AvatarTints.size).toInt()])
                        Column(Modifier.weight(1f)) {
                            Text(g.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${g.count} ${if (g.count == 1) "number" else "numbers"} · used by $used " +
                                    if (used == 1) "schedule" else "schedules",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item {
                Text(
                    "Each person gets their own text, sent one at a time from your number. Replies come back to your normal messaging app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** Opens the system contact picker filtered to phone numbers; no contacts permission needed. */
internal class PickPhone : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit) =
        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

internal fun readPhone(context: Context, uri: Uri): Member? {
    val cols = arrayOf(
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
        ContactsContract.CommonDataKinds.Phone.NUMBER,
    )
    return context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
        if (c.moveToFirst()) Member(name = c.getString(0).orEmpty(), number = c.getString(1).orEmpty()) else null
    }
}

private val numberRegex = Regex("""\+?\d[\d\s().-]{5,}\d""")

/** Parses pasted text: one entry per line (or comma/semicolon), with an optional name around the number. */
private fun parsePasted(text: String): List<Member> =
    text.split('\n', ',', ';').mapNotNull { line ->
        val match = numberRegex.find(line) ?: return@mapNotNull null
        val name = line.removeRange(match.range).trim(' ', '-', ':', '\t', '<', '>', '(', ')')
        Member(name = name, number = match.value.trim())
    }

private fun digitCount(s: String) = s.count { it.isDigit() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupEditScreen(vm: AppViewModel, id: Long, onDone: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    val members = remember { mutableStateListOf<Member>() }
    var loaded by remember { mutableStateOf(id == 0L) }
    LaunchedEffect(id) {
        if (id != 0L) {
            name = vm.loadGroup(id)?.name.orEmpty()
            members.clear()
            members.addAll(vm.loadMembers(id))
            loaded = true
        }
    }

    var newName by remember { mutableStateOf("") }
    var newNumber by remember { mutableStateOf("") }
    var showPaste by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun addMember(m: Member) {
        if (digitCount(m.number) < 7) return
        if (members.none { digitCount(it.number) > 0 && it.number.filter(Char::isDigit) == m.number.filter(Char::isDigit) }) {
            members.add(m)
        }
    }

    val pickContact = rememberLauncherForActivityResult(PickPhone()) { uri ->
        uri?.let { readPhone(context, it) }?.let { addMember(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (id == 0L) "New group" else "Edit group") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    Button(
                        onClick = {
                            error = when {
                                name.isBlank() -> "Give the group a name"
                                members.isEmpty() -> "Add at least one number"
                                else -> null
                            }
                            if (error == null) vm.saveGroup(RecipientGroup(id = id, name = name.trim()), members.toList(), onDone)
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text("Save") }
                },
            )
        },
    ) { padding ->
        if (!loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            Column(
                Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium) }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Group name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionLabel("Add a number")
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Name (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newNumber,
                            onValueChange = { newNumber = it },
                            label = { Text("Phone number") },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = Mono),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = digitCount(newNumber) >= 7,
                            onClick = {
                                addMember(Member(name = newName.trim(), number = newNumber.trim()))
                                newName = ""
                                newNumber = ""
                                error = null
                            },
                            modifier = Modifier.height(56.dp).offset(y = 4.dp),
                        ) { Text("Add") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { pickContact.launch(Unit) }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Outlined.Contacts, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("From contacts")
                        }
                        OutlinedButton(onClick = { showPaste = true }, modifier = Modifier.weight(1f).height(48.dp)) {
                            Icon(Icons.Outlined.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Paste a list")
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row {
                        SectionLabel("Members")
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${members.size} ${if (members.size == 1) "number" else "numbers"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (members.isEmpty()) {
                        EmptyState("No numbers yet", "Type one above, pick from contacts, or paste a list.")
                    } else {
                        AppCard {
                            members.forEachIndexed { i, m ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Initials(initialsOf(m.name), AvatarTints[i % AvatarTints.size])
                                    Column(Modifier.weight(1f)) {
                                        Text(m.name.ifBlank { "No name" }, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            m.number,
                                            fontFamily = Mono,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { members.removeAt(i) }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Remove ${m.name.ifBlank { m.number }}")
                                    }
                                }
                            }
                        }
                    }
                }

                if (id != 0L) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete group")
                    }
                }
            }
        }

        if (showPaste) {
            AlertDialog(
                onDismissRequest = { showPaste = false },
                title = { Text("Paste a list") },
                text = {
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = { pasteText = it },
                        placeholder = { Text("Alex, 208-555-0142\nJordan 208 555 0177") },
                        minLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        parsePasted(pasteText).forEach { addMember(it) }
                        pasteText = ""
                        showPaste = false
                    }) { Text("Add numbers") }
                },
                dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Cancel") } },
            )
        }

        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Delete group?") },
                text = { Text("Schedules sending to \"$name\" will fail until you pick another group.") },
                confirmButton = {
                    TextButton(onClick = { confirmDelete = false; vm.deleteGroup(id, onDone) }) { Text("Delete") }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            )
        }
    }
}
