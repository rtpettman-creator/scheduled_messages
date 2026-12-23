package org.fossify.messages.quickfilters

import android.content.Context
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.Folder
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.PickPhone
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.readPhone
import org.fossify.messages.scheduled.ui.theme.AppTheme
import org.fossify.messages.scheduled.work.ReplyTracker

/** Make and edit the quick filters shown under the inbox tabs. */
class QuickFiltersActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val openId = intent.getLongExtra(EXTRA_FILTER_ID, 0L)
        // The tab the main screen was showing: new filters go under it.
        val currentFolder = intent.getLongExtra(EXTRA_FOLDER_ID, -1L).takeIf { it >= 0 }
        // Opened from a chip's long-press: go straight to that filter, and back closes the screen.
        val direct = openId != 0L
        setContent {
            AppTheme {
                var filters by remember { mutableStateOf(QuickFilters.load(this)) }
                val folders by remember { AppDatabase.get(this).dao().foldersFlow() }
                    .collectAsStateWithLifecycle(emptyList())
                var editing by remember { mutableStateOf(filters.firstOrNull { it.id == openId }) }

                fun store(list: List<QuickFilter>) {
                    filters = list
                    QuickFilters.save(this, list)
                }

                fun closeEditor() = if (direct) finish() else editing = null

                val e = editing
                if (e == null) {
                    QuickFilterListScreen(
                        filters = filters,
                        folders = folders,
                        onBack = ::finish,
                        onOpen = { editing = it },
                        onNew = { editing = QuickFilter(id = System.currentTimeMillis(), name = "", folderId = currentFolder) },
                        onMove = { from, to ->
                            if (to in filters.indices) {
                                store(filters.toMutableList().apply { add(to, removeAt(from)) })
                            }
                        },
                    )
                } else {
                    BackHandler { closeEditor() }
                    QuickFilterEditScreen(
                        filter = e,
                        folders = folders,
                        onSave = { saved ->
                            val i = filters.indexOfFirst { it.id == saved.id }
                            store(if (i >= 0) filters.toMutableList().apply { set(i, saved) } else filters + saved)
                            closeEditor()
                        },
                        onDelete = {
                            store(filters.filter { it.id != e.id })
                            closeEditor()
                        },
                        onCancel = { closeEditor() },
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_FILTER_ID = "filter_id"
        const val EXTRA_FOLDER_ID = "folder_id"

        /** [folderId] is the tab being shown (null = Inbox); new filters default to it. */
        fun intent(context: Context, filterId: Long = 0L, folderId: Long? = null) =
            Intent(context, QuickFiltersActivity::class.java)
                .putExtra(EXTRA_FILTER_ID, filterId)
                .putExtra(EXTRA_FOLDER_ID, folderId ?: -1L)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickFilterListScreen(
    filters: List<QuickFilter>,
    folders: List<Folder>,
    onBack: () -> Unit,
    onOpen: (QuickFilter) -> Unit,
    onNew: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Quick filters") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New filter") },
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
                    "Quick filters",
                    "Each filter is a chip under the Inbox or one folder. Tap it to see only that tab's conversations " +
                        "with its people (group texts included) or with texts containing its keywords. Long-press a chip to edit it.",
                )
            }
            if (filters.isEmpty()) {
                item { EmptyState("No quick filters yet", "Example: \"Family\" with your spouse and kids.") }
            }
            itemsIndexed(filters, key = { _, f -> f.id }) { i, f ->
                AppCard(onClick = { onOpen(f) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(f.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Under ${tabName(f.folderId, folders)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                (f.people.map { it.name.ifBlank { it.number } } + f.keywords.map { "\"$it\"" })
                                    .joinToString().ifBlank { "Nothing to match yet" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { onMove(i, i - 1) }, enabled = i > 0) {
                            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move left")
                        }
                        IconButton(onClick = { onMove(i, i + 1) }, enabled = i < filters.lastIndex) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move right")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickFilterEditScreen(
    filter: QuickFilter,
    folders: List<Folder>,
    onSave: (QuickFilter) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    var f by remember { mutableStateOf(filter) }
    var keywordText by remember { mutableStateOf(filter.keywords.joinToString(", ")) }
    var confirmDelete by remember { mutableStateOf(false) }
    val isNew = remember { QuickFilters.load(context).none { it.id == filter.id } }
    val pickPerson = rememberLauncherForActivityResult(PickPhone()) { uri ->
        val m = uri?.let { readPhone(context, it) } ?: return@rememberLauncherForActivityResult
        val key = ReplyTracker.key(m.number)
        if (key.isNotEmpty() && f.people.none { ReplyTracker.key(it.number) == key }) {
            f = f.copy(people = f.people + FilterPerson(m.number.trim(), m.name.replace('\n', ' ').trim()))
        }
    }
    val keywords = QuickFilters.parseKeywords(keywordText)
    val canSave = f.name.isNotBlank() && (f.people.isNotEmpty() || keywords.isNotEmpty())
    fun saved() = f.copy(name = f.name.trim(), keywords = keywords)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "New quick filter" else "Edit quick filter") },
                navigationIcon = {
                    IconButton(onClick = onCancel) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    TextButton(onClick = { onSave(saved()) }, enabled = canSave) { Text("Save") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = f.name,
                onValueChange = { f = f.copy(name = it) },
                label = { Text("Chip name") },
                placeholder = { Text("Family") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Column {
                SectionLabel("Show under")
                val tabs = listOf<Long?>(null) + folders.map { it.id }
                tabs.forEach { id ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = f.folderId == id, onClick = { f = f.copy(folderId = id) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = f.folderId == id, onClick = { f = f.copy(folderId = id) })
                        Text(tabName(id, folders))
                    }
                }
            }

            Column {
                SectionLabel("People")
                if (f.people.isEmpty()) {
                    Text(
                        "Nobody yet. Add people, keywords, or both.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                f.people.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name.ifBlank { p.number })
                            if (p.name.isNotBlank()) {
                                Text(p.number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { f = f.copy(people = f.people - p) }) {
                            Icon(Icons.Filled.Close, contentDescription = "Remove ${p.name.ifBlank { p.number }}")
                        }
                    }
                }
                OutlinedButton(onClick = { pickPerson.launch(Unit) }) { Text("Add person") }
            }

            Column {
                SectionLabel("Keywords")
                OutlinedTextField(
                    value = keywordText,
                    onValueChange = { keywordText = it },
                    placeholder = { Text("microsoft, chase") },
                    supportingText = {
                        Text(
                            "Separate with commas. A conversation matches when any of its texts, or its name, " +
                                "contains one of these (capitals don't matter)."
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Button(onClick = { onSave(saved()) }, enabled = canSave, modifier = Modifier.fillMaxWidth()) {
                Text("Save")
            }
            if (!isNew) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Delete filter", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${f.name}\"?") },
            text = { Text("Only the chip goes away. No texts are deleted.") },
            confirmButton = { TextButton(onClick = onDelete) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** "Inbox" or the folder's name; a deleted folder reads as Inbox, where its chip falls back to. */
private fun tabName(folderId: Long?, folders: List<Folder>): String =
    folders.firstOrNull { it.id == folderId }?.name ?: "Inbox"
