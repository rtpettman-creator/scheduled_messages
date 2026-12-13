package org.fossify.messages.summary

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.activities.ThreadActivity
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.SwitchRow
import org.fossify.messages.scheduled.ui.theme.AppTheme
import java.time.LocalDate

/** Who's waiting on a reply, and a summary of the day's texts. */
class SummaryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val startYesterday = intent.getBooleanExtra(EXTRA_YESTERDAY, false)
        setContent { AppTheme { SummaryScreen(startYesterday, onBack = ::finish) } }
    }

    companion object {
        const val EXTRA_YESTERDAY = "yesterday"
    }
}

private fun openThread(context: Context, threadId: Long, title: String) {
    context.startActivity(
        Intent(context, ThreadActivity::class.java).putExtra(THREAD_ID, threadId).putExtra(THREAD_TITLE, title)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SummaryScreen(startYesterday: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var yesterday by remember { mutableStateOf(startYesterday) }
    var summary by remember { mutableStateOf<DaySummary?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    // Reload when coming back from a conversation (you may have just replied).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    LaunchedEffect(yesterday, refresh) {
        summary = withContext(Dispatchers.IO) {
            try {
                Summaries.summarize(context, if (yesterday) LocalDate.now().minusDays(1) else LocalDate.now())
            } catch (e: Exception) {
                null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Summary") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        val s = summary
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "header") {
                ScreenHeader(
                    "Needs a reply",
                    "People who texted you last in the past two weeks. Tap to open; ✓ hides one until they text again. " +
                        "Groups, folders, archived chats and businesses are left out.",
                )
            }
            if (s == null) {
                item(key = "loading") { Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                if (s.waiting.isEmpty()) {
                    item(key = "caughtup") { EmptyState("You're all caught up", "Nobody is waiting on a reply.") }
                }
                items(s.waiting, key = { "w${it.threadId}" }) { w ->
                    AppCard(onClick = { openThread(context, w.threadId, w.name) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row {
                                    Text(
                                        w.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        DateUtils.getRelativeTimeSpanString(w.since).toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    w.snippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { Summaries.markDone(context, w) }
                                    refresh++
                                }
                            }) { Icon(Icons.Filled.Check, contentDescription = "Done, hide ${w.name}") }
                        }
                    }
                }

                item(key = "stats") {
                    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            listOf(false to "Today", true to "Yesterday").forEachIndexed { i, (value, label) ->
                                SegmentedButton(
                                    selected = yesterday == value,
                                    onClick = { yesterday = value },
                                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                                ) { Text(label) }
                            }
                        }
                        DayStats(s)
                    }
                }
                if (s.people.isNotEmpty()) item(key = "people") { SectionLabel("People") }
                items(s.people, key = { "p${it.threadId}" }) { p ->
                    AppCard(onClick = { openThread(context, p.threadId, p.name) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                listOfNotNull(
                                    "${p.received} in".takeIf { p.received > 0 },
                                    "${p.sent} out".takeIf { p.sent > 0 },
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (p.received > 0 && !p.replied) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            item(key = "settings") { NotificationSettings() }
        }
    }
}

@Composable
private fun DayStats(s: DaySummary) {
    AppCard {
        @Composable
        fun line(label: String, value: String) = Row {
            Text(label, modifier = Modifier.weight(1f))
            Text(value, fontWeight = FontWeight.SemiBold)
        }
        line("Texts from people", "${s.received} from ${s.peopleWhoTexted}")
        line("You replied to", if (s.peopleWhoTexted == 0) "—" else "${s.repliedTo} of ${s.peopleWhoTexted}")
        line("Texts you sent", "${s.sent}")
        if (s.scheduledSent > 0) line("Scheduled texts sent", "${s.scheduledSent}")
        if (s.autoReplies > 0) line("Auto-replies sent", "${s.autoReplies}")
        if (s.inFolders > 0) line("Texts filed in folders", "${s.inFolders}")
    }
}

@Composable
private fun NotificationSettings() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(DailySummary.isOn(context)) }
    var minute by remember { mutableIntStateOf(DailySummary.minute(context)) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun save() {
        DailySummary.set(context, on, minute)
        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Email settings
    val scope = rememberCoroutineScope()
    var emailOn by remember { mutableStateOf(SummaryEmail.isOn(context)) }
    var url by remember { mutableStateOf(SummaryEmail.url(context)) }
    var token by remember { mutableStateOf(SummaryEmail.token(context)) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    fun saveEmail() = SummaryEmail.set(context, emailOn, url, token)

    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("Daily summary")
        AppCard {
            OutlinedButton(onClick = {
                TimePickerDialog(
                    context,
                    { _, h, m -> minute = h * 60 + m; save() },
                    minute / 60, minute % 60, DateFormat.is24HourFormat(context),
                ).show()
            }) {
                val h = minute / 60
                Text("Every day at ${(h + 11) % 12 + 1}:${"%02d".format(minute % 60)} ${if (h < 12) "AM" else "PM"}")
            }
            Text(
                if (DailySummary.coversYesterday(minute)) "Morning times summarize yesterday." else "Afternoon and evening times summarize today.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow("Notification", "Show the summary as a notification", on) {
                on = it
                save()
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow("Email", "Email it to you through your Apps Script mailer", emailOn) {
                emailOn = it
                saveEmail()
            }
            if (emailOn) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; saveEmail(); testResult = null },
                    label = { Text("Mailer web app URL") },
                    placeholder = { Text("https://script.google.com/macros/s/…/exec") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it; saveEmail(); testResult = null },
                    label = { Text("Token") },
                    supportingText = { Text("The TOKEN script property in the mailer") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    enabled = !testing && url.isNotBlank() && token.isNotBlank(),
                    onClick = {
                        testing = true
                        testResult = "Sending…"
                        scope.launch {
                            testResult = withContext(Dispatchers.IO) {
                                try {
                                    val s = Summaries.summarize(context, LocalDate.now())
                                    SummaryEmail.send(context, SummaryEmail.subject(s, test = true), SummaryEmail.text(context, s), SummaryEmail.html(s))
                                        ?.let { "Didn't send: $it" }
                                        ?: "Sent. Check your inbox."
                                } catch (e: Exception) {
                                    "Didn't send: ${e.javaClass.simpleName} ${e.message.orEmpty()}"
                                }
                            }
                            testing = false
                        }
                    },
                ) { Text("Send test email") }
                testResult?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (it.startsWith("Didn't")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "The email includes names and short previews of texts waiting for a reply. It's sent through your " +
                        "own Google account; nothing is stored by the script.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
