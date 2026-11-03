package org.fossify.messages.templates

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.MessageTemplate
import org.fossify.messages.scheduled.data.TemplateValue
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.MessageBox
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.theme.AppTheme

/** Create message templates and the saved values their placeholders can use. */
class TemplatesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                var editing by remember { mutableStateOf<MessageTemplate?>(null) }
                val t = editing
                if (t == null) {
                    TemplateListScreen(onBack = ::finish, onOpen = { editing = it })
                } else {
                    BackHandler { editing = null }
                    TemplateEditScreen(t, onDone = { editing = null })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TemplateListScreen(onBack: () -> Unit, onOpen: (MessageTemplate) -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val templates by dao.templatesFlow().collectAsStateWithLifecycle(emptyList())
    val values by dao.templateValuesFlow().collectAsStateWithLifecycle(emptyList())
    var editingValue by remember { mutableStateOf<TemplateValue?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Templates") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onOpen(MessageTemplate()) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New template") },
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
                    "Templates",
                    "In a conversation, tap the template button next to the message box to insert one, " +
                        "filled in for that person.",
                )
            }
            if (templates.isEmpty()) {
                item {
                    EmptyState(
                        "No templates yet",
                        "Example: \"Hi {first_name}, are you still good for {time} at {location}?\"",
                    )
                }
            }
            items(templates, key = { "t-${it.id}" }) { t ->
                AppCard(onClick = { onOpen(t) }) {
                    Text(t.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        t.body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                    )
                }
            }

            item {
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Saved values", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Set a placeholder once and every template uses it. Placeholders that aren't saved " +
                            "here or contact names are asked for each time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(values, key = { "v-${it.id}" }) { v ->
                // Name above value: long values like meeting links must not squeeze the name.
                AppCard(onClick = { editingValue = v }) {
                    Text("{${v.name}}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        v.value,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            item {
                OutlinedButton(onClick = { editingValue = TemplateValue() }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text("Add saved value", modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }

    editingValue?.let { v -> SavedValueDialog(v, existing = values, onDismiss = { editingValue = null }) }
}

@Composable
private fun SavedValueDialog(value: TemplateValue, existing: List<TemplateValue>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(value.name) }
    var text by remember { mutableStateOf(value.value) }
    val key = TemplateFiller.key(name)
    val error = when {
        name.isBlank() -> null
        !Regex("[a-z][a-z0-9_]*").matches(key) -> "Use letters, numbers and spaces, starting with a letter"
        key in TemplateFiller.CONTACT_KEYS -> "{$key} is filled from the contact"
        existing.any { it.name == key && it.id != value.id } -> "{$key} is already saved"
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (value.id == 0L) "Add saved value" else "Edit saved value") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Placeholder") },
                    placeholder = { Text("location") },
                    prefix = { Text("{") },
                    suffix = { Text("}") },
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Value") },
                    placeholder = { Text("Ward building") },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.upsertTemplateValue(value.copy(name = key, value = text)) }
                        onDismiss()
                    }
                },
                enabled = name.isNotBlank() && error == null,
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (value.id != 0L) {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { dao.deleteTemplateValue(value.id) }
                            onDismiss()
                        }
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TemplateEditScreen(template: MessageTemplate, onDone: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(template.name) }
    var body by remember { mutableStateOf(TextFieldValue(template.body)) }
    var saved by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    var askingCustom by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        saved = withContext(Dispatchers.IO) { dao.templateValuesSync().associate { it.name to it.value } }
    }

    /** Inserts "{key}" at the cursor. */
    fun insert(key: String) {
        val token = "{$key}"
        val sel = body.selection
        val text = body.text.replaceRange(sel.min, sel.max, token)
        body = TextFieldValue(text, TextRange(sel.min + token.length))
    }

    fun save() {
        error = when {
            name.isBlank() -> "Give the template a name"
            body.text.isBlank() -> "Write the message"
            else -> null
        }
        if (error != null) return
        scope.launch {
            withContext(Dispatchers.IO) {
                dao.upsertTemplate(template.copy(name = name.trim(), body = body.text))
            }
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (template.id == 0L) "New template" else "Edit template") },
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
                value = name,
                onValueChange = { name = it; error = null },
                label = { Text("Template name") },
                placeholder = { Text("Appointment reminder") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it; error = null },
                label = { Text("Message") },
                placeholder = { Text("Hi {first_name}, are you still good for {time}?") },
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
            )

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SectionLabel("Insert a placeholder")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TemplateFiller.CONTACT_KEYS.forEach { k ->
                        AssistChip(onClick = { insert(k) }, label = { Text("{$k}") })
                    }
                    saved.keys.forEach { k ->
                        AssistChip(onClick = { insert(k) }, label = { Text("{$k}") })
                    }
                    AssistChip(
                        onClick = { askingCustom = true },
                        label = { Text("Ask each time…") },
                        leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    )
                }
            }

            val asks = TemplateFiller.askKeys(body.text, saved)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("Preview for \"Rachel Pett\"")
                MessageBox(TemplateFiller.fill(body.text, listOf("Rachel Pett"), saved).ifBlank { " " })
                if (asks.isNotEmpty()) {
                    Text(
                        "You'll be asked for: " + asks.joinToString { TemplateFiller.label(it) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (template.id != 0L) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete template", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (askingCustom) {
        var custom by remember { mutableStateOf("") }
        val key = TemplateFiller.key(custom)
        val valid = Regex("[a-z][a-z0-9_]*").matches(key)
        AlertDialog(
            onDismissRequest = { askingCustom = false },
            title = { Text("Ask-each-time placeholder") },
            text = {
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it },
                    label = { Text("Name") },
                    placeholder = { Text("time") },
                    supportingText = { Text("You'll fill this in each time you use the template.") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = { insert(key); askingCustom = false }, enabled = valid) { Text("Insert") }
            },
            dismissButton = { TextButton(onClick = { askingCustom = false }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this template?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.deleteTemplate(template.id) }
                        onDone()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
