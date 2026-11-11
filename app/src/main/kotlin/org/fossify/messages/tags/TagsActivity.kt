package org.fossify.messages.tags

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.activities.ThreadActivity
import org.fossify.messages.extensions.conversationsDB
import org.fossify.messages.extensions.deleteMessage
import org.fossify.messages.extensions.updateLastConversationMessage
import org.fossify.messages.helpers.SEARCHED_MESSAGE_ID
import org.fossify.messages.helpers.refreshConversations
import org.fossify.messages.helpers.refreshMessages
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.models.Conversation
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.TagWithCounts
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.theme.AppTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Browse tags and everything that carries them. */
class TagsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                var open by remember { mutableStateOf<TagWithCounts?>(null) }
                val tag = open
                if (tag == null) {
                    TagListScreen(onBack = ::finish, onOpen = { open = it })
                } else {
                    BackHandler { open = null }
                    TagDetailScreen(tag, onBack = { open = null })
                }
            }
        }
    }
}

private fun openThread(context: Context, threadId: Long, title: String, messageId: Long = -1) {
    context.startActivity(
        Intent(context, ThreadActivity::class.java)
            .putExtra(THREAD_ID, threadId)
            .putExtra(THREAD_TITLE, title)
            .putExtra(SEARCHED_MESSAGE_ID, messageId)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagListScreen(onBack: () -> Unit, onOpen: (TagWithCounts) -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val tags by dao.tagsWithCountsFlow().collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    // Drop tags on messages or conversations that have since been deleted; the counts update live.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { TagCleanup.prune(context) } }
    val shown = tags.filter { it.name.contains(query.trim().removePrefix("#"), ignoreCase = true) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Tags") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                ScreenHeader(
                    "Tags",
                    "Tag a conversation by long-pressing it (or ⋮ → Tag… inside it). Tag a single message by " +
                        "long-pressing the message. You can also type #tag in the main search box.",
                )
            }
            if (tags.isNotEmpty()) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Find a tag") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (tags.isEmpty()) {
                item { EmptyState("No tags yet", "Tags you create while tagging conversations or messages show up here.") }
            }
            items(shown, key = { it.id }) { t ->
                AppCard(onClick = { onOpen(t) }) {
                    Text("#${t.name}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${t.conversations} conversation(s) · ${t.messages} message(s)",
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
private fun TagDetailScreen(tag: TagWithCounts, onBack: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    val threadIds by dao.threadsWithTagFlow(tag.id).collectAsStateWithLifecycle(emptyList())
    val messages by dao.messagesWithTagFlow(tag.id).collectAsStateWithLifecycle(emptyList())
    var conversations by remember { mutableStateOf<Map<Long, Conversation>>(emptyMap()) }
    var name by remember { mutableStateOf(tag.name) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDeleteMessages by remember { mutableStateOf(false) }
    val fmt = remember { DateTimeFormatter.ofPattern("MMM d, yyyy · h:mm a") }

    // Titles for tagged conversations and for the conversations tagged messages are in.
    LaunchedEffect(threadIds, messages) {
        conversations = withContext(Dispatchers.IO) {
            (threadIds + messages.map { it.threadId }).distinct()
                .mapNotNull { context.conversationsDB.getConversationWithThreadId(it) }
                .associateBy { it.threadId }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("#$name") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { renaming = true }) { Icon(Icons.Filled.Edit, contentDescription = "Rename tag") }
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (threadIds.isEmpty() && messages.isEmpty()) {
                item { EmptyState("Nothing tagged #$name", "Tagged conversations and messages will show here.") }
            }
            if (threadIds.isNotEmpty()) {
                item { SectionLabel("Conversations") }
                items(threadIds, key = { "c-$it" }) { threadId ->
                    val c = conversations[threadId]
                    AppCard(onClick = { openThread(context, threadId, c?.title.orEmpty()) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(c?.title ?: "Conversation no longer exists", style = MaterialTheme.typography.titleSmall)
                                c?.snippet?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(onClick = {
                                scope.launch(Dispatchers.IO) { dao.removeConversationTag(threadId, tag.id) }
                            }) { Icon(Icons.Filled.Close, contentDescription = "Remove tag") }
                        }
                    }
                }
            }
            if (messages.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Messages", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { confirmDeleteMessages = true }) {
                            Text("Delete these messages", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                items(messages, key = { "m-${it.messageId}-${it.isMms}" }) { m ->
                    val title = conversations[m.threadId]?.title.orEmpty()
                    AppCard(onClick = { openThread(context, m.threadId, title, m.messageId) }) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    Instant.ofEpochSecond(m.date.toLong()).atZone(ZoneId.systemDefault()).format(fmt),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(m.body.ifBlank { "(picture or attachment)" }, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = {
                                scope.launch(Dispatchers.IO) { dao.removeMessageTag(m.messageId, m.isMms, tag.id) }
                            }) { Icon(Icons.Filled.Close, contentDescription = "Remove tag") }
                        }
                    }
                }
            }
        }
    }

    if (renaming) {
        var text by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename tag") },
            text = { OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newName = text.trim().removePrefix("#").trim()
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                val existing = dao.tagByName(newName)
                                if (existing != null && existing.id != tag.id) false else { dao.renameTag(tag.id, newName); true }
                            }
                            if (ok) name = newName
                            renaming = false
                        }
                    },
                    enabled = text.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }

    if (confirmDeleteMessages) {
        val count = messages.size
        AlertDialog(
            onDismissRequest = { confirmDeleteMessages = false },
            title = { Text("Delete $count message(s)?") },
            text = {
                Text(
                    "This permanently deletes every message tagged #$name from your phone. It can't be undone. " +
                        "Tagged conversations and other messages in them are kept."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteMessages = false
                    val toDelete = messages
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            toDelete.forEach { m ->
                                context.deleteMessage(m.messageId, m.isMms)
                                dao.removeMessageTag(m.messageId, m.isMms, tag.id)
                            }
                            context.updateLastConversationMessage(toDelete.map { it.threadId }.distinct())
                        }
                        refreshMessages()
                        refreshConversations()
                        Toast.makeText(context, "Deleted ${toDelete.size} message(s)", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteMessages = false }) { Text("Cancel") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete #$name?") },
            text = { Text("The tag is removed from everything it's on. No messages are deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.deleteTag(tag.id) }
                        onBack()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
