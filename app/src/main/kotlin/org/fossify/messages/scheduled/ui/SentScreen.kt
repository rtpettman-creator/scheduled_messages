package org.fossify.messages.scheduled.ui

import android.content.Intent
import android.telephony.PhoneNumberUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.scheduled.data.SentMessage
import org.fossify.messages.scheduled.work.SentDeleter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Every text the schedules have sent, searchable; tap one to open its conversation. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SentScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    val results by remember(query) { vm.searchSent(query) }.collectAsStateWithLifecycle(emptyList())
    val fmt = remember { DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a") }

    fun open(m: SentMessage) = scope.launch {
        val numbers = m.numbers.split(',').map { PhoneNumberUtils.normalizeNumber(it.trim()) }.filter { it.isNotEmpty() }
        if (numbers.isEmpty()) return@launch
        val threadId = withContext(Dispatchers.IO) { context.getThreadId(numbers.toSet()) }
        context.startActivity(
            Intent(context, ThreadActivity::class.java)
                .putExtra(THREAD_ID, threadId)
                .putExtra(THREAD_TITLE, m.recipients)
        )
    }

    // Long-press starts selecting, like the conversation list.
    var selected by remember { mutableStateOf(setOf<Long>()) }
    val selecting = selected.isNotEmpty()
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(enabled = selecting) { selected = emptySet() }

    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            if (selecting) {
                TopAppBar(
                    title = { Text("${selected.size} / ${results.size}") },
                    navigationIcon = {
                        IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Filled.Close, contentDescription = "Cancel") }
                    },
                    actions = {
                        IconButton(onClick = { selected = results.map { it.id }.toSet() }) {
                            Icon(Icons.Filled.SelectAll, contentDescription = "Select all")
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete")
                        }
                    },
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                ScreenHeader(
                    "Sent",
                    "Texts your schedules sent, newest first. Tap one to open the conversation; long-press to select and delete.",
                )
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search text, name, number or schedule") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (results.isEmpty()) {
                item {
                    if (query.isBlank()) {
                        EmptyState("Nothing sent yet", "Texts sent by your schedules (including test sends) will show up here.")
                    } else {
                        EmptyState("No matches", "Nothing sent by a schedule contains \"$query\".")
                    }
                }
            }
            items(results, key = { it.id }) { m ->
                val isSelected = m.id in selected
                fun toggle() { selected = if (isSelected) selected - m.id else selected + m.id }
                OutlinedCard(
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = { if (selecting) toggle() else open(m) },
                            onLongClick = { toggle() },
                        ),
                ) {
                  Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            m.recipients,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            Instant.ofEpochMilli(m.at).atZone(ZoneId.systemDefault()).format(fmt),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        listOfNotNull(
                            m.scheduleName.ifBlank { null },
                            if (m.isGroup) "Group text" else null,
                            if (m.isTest) "Test send" else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(m.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                  }
                }
            }
        }
    }

    if (confirmDelete) {
        var alsoTexts by remember { mutableStateOf(true) }
        val rows = results.filter { it.id in selected }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${rows.size} sent item${if (rows.size == 1) "" else "s"}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("They're removed from this Sent list.")
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = alsoTexts, onValueChange = { alsoTexts = it }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = alsoTexts, onCheckedChange = null)
                        Text("Also delete the texts from the conversations", modifier = Modifier.padding(start = 8.dp))
                    }
                    if (alsoTexts) {
                        Text(
                            "This permanently deletes them from your phone. It can't be undone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) { SentDeleter.delete(context, rows, alsoTexts) }
                        selected = emptySet()
                        val message = if (alsoTexts) {
                            "Removed ${rows.size} from Sent · deleted $removed text${if (removed == 1) "" else "s"}"
                        } else {
                            "Removed ${rows.size} from Sent"
                        }
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
