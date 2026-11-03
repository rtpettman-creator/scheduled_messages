package org.fossify.messages.scheduled.ui

import android.content.Intent
import android.telephony.PhoneNumberUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Every text the schedules have sent, searchable; tap one to open its conversation. */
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

    Scaffold(contentWindowInsets = WindowInsets.statusBars) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { ScreenHeader("Sent", "Texts your schedules sent, newest first. Tap one to open the conversation.") }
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
                AppCard(onClick = { open(m) }) {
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
