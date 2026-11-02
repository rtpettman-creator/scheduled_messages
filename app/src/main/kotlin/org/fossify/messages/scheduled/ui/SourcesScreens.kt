package org.fossify.messages.scheduled.ui

import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.fossify.messages.scheduled.data.Source
import org.fossify.messages.scheduled.work.FetchResult
import org.fossify.messages.scheduled.work.SmsSender
import org.fossify.messages.scheduled.work.SourceFetcher
import kotlinx.coroutines.launch

@Composable
fun SourcesScreen(vm: AppViewModel, onOpen: (Long) -> Unit) {
    val sources by vm.sources.collectAsStateWithLifecycle()
    val schedules by vm.schedules.collectAsStateWithLifecycle()

    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onOpen(0L) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Add source") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ScreenHeader("Sources", "Apps Script endpoints that return a message") }
            if (sources.isEmpty()) {
                item {
                    EmptyState(
                        "No sources yet",
                        "Deploy your Apps Script as a web app, then add its /exec URL and function name here.",
                    )
                }
            }
            items(sources, key = { it.id }) { src ->
                val used = schedules.count { it.sourceId == src.id }
                AppCard(onClick = { onOpen(src.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            src.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (used == 1) "1 schedule" else "$used schedules",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            src.url.removePrefix("https://"),
                            fontFamily = Mono,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "fn=${src.fn}",
                            fontFamily = Mono,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    StatusLine(src.lastStatus, src.lastOk)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceEditScreen(vm: AppViewModel, id: Long, onDone: () -> Unit) {
    var draft by remember { mutableStateOf<Source?>(null) }
    LaunchedEffect(id) { draft = vm.loadSource(id) ?: Source() }
    val scope = rememberCoroutineScope()
    var showToken by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<FetchResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val s = draft

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (id == 0L) "New source" else "Edit source") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    Button(
                        onClick = {
                            if (s != null) {
                                error = when {
                                    s.name.isBlank() -> "Give the source a name"
                                    !s.url.trim().startsWith("https://") -> "Enter the web app's https:// URL"
                                    else -> null
                                }
                                if (error == null) vm.saveSource(s.copy(url = s.url.trim()), onDone)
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
            Column(
                Modifier
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium) }

                OutlinedTextField(
                    value = s.name,
                    onValueChange = { draft = s.copy(name = it) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.url,
                    onValueChange = { draft = s.copy(url = it); result = null },
                    label = { Text("Web app URL") },
                    supportingText = { Text("The /exec link from Deploy → Manage deployments") },
                    textStyle = TextStyle(fontFamily = Mono),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.fn,
                    onValueChange = { draft = s.copy(fn = it.trim()); result = null },
                    label = { Text("Function (fn)") },
                    textStyle = TextStyle(fontFamily = Mono),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.token,
                    onValueChange = { draft = s.copy(token = it); result = null },
                    label = { Text("Token") },
                    textStyle = TextStyle(fontFamily = Mono),
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                if (showToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showToken) "Hide token" else "Show token",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s.extraParams,
                    onValueChange = { draft = s.copy(extraParams = it); result = null },
                    label = { Text("Extra parameters") },
                    placeholder = { Text("sheet=Messages", fontFamily = Mono) },
                    supportingText = { Text("One key=value per line") },
                    textStyle = TextStyle(fontFamily = Mono),
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Response format")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = s.jsonMode, onClick = { draft = s.copy(jsonMode = true) }, label = { Text("JSON field") })
                        FilterChip(selected = !s.jsonMode, onClick = { draft = s.copy(jsonMode = false) }, label = { Text("Plain text") })
                    }
                    if (s.jsonMode) {
                        OutlinedTextField(
                            value = s.jsonField,
                            onValueChange = { draft = s.copy(jsonField = it.trim()) },
                            label = { Text("Read field") },
                            textStyle = TextStyle(fontFamily = Mono),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Request the app will make")
                    val masked = if (s.token.isBlank()) "" else "••••••"
                    Text(
                        "GET " + Uri.decode(SourceFetcher.buildUrl(s, masked)),
                        fontFamily = Mono,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFE6E9EE),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF15181D), RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    )
                }

                Button(
                    enabled = !testing,
                    onClick = {
                        testing = true
                        scope.launch {
                            result = vm.testFetch(s)
                            testing = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (testing) "Testing…" else "Test fetch")
                }

                result?.let { r ->
                    AppCard {
                        StatusLine(if (r.millis > 0) "${r.status} · ${r.millis} ms" else r.status, r.ok)
                        if (r.ok && r.perPerson) {
                            SectionLabel("PER-PERSON LIST · ${r.items.size}")
                            OutgoingPreview(r.items, max = 10)
                        } else if (r.ok) {
                            SectionLabel("MESSAGE")
                            MessageBox(r.message.ifEmpty { "(blank — a schedule would skip this week)" })
                            Text(
                                "${r.message.length} characters · ${SmsSender.segments(r.message)} SMS segment(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (s.id != 0L) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Delete source")
                    }
                }
            }

            if (confirmDelete) {
                AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("Delete source?") },
                    text = { Text("Schedules using \"${s.name}\" will fail until you pick another source.") },
                    confirmButton = {
                        TextButton(onClick = { confirmDelete = false; vm.deleteSource(s.id, onDone) }) { Text("Delete") }
                    },
                    dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
                )
            }
        }
    }
}
