package org.fossify.messages.autoreply

import kotlin.math.roundToInt
import kotlin.math.abs
import org.fossify.messages.scheduled.data.SavedPlace
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import android.location.Location
import android.Manifest
import android.app.TimePickerDialog
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.messages.folders.FolderRules
import org.fossify.messages.scheduled.data.AppDatabase
import org.fossify.messages.scheduled.data.AutoReply
import org.fossify.messages.scheduled.ui.AppCard
import org.fossify.messages.scheduled.ui.DAY_NAMES
import org.fossify.messages.scheduled.ui.EmptyState
import org.fossify.messages.scheduled.ui.ScreenHeader
import org.fossify.messages.scheduled.ui.SectionLabel
import org.fossify.messages.scheduled.ui.SwitchRow
import org.fossify.messages.scheduled.ui.theme.AppTheme
import org.fossify.messages.scheduled.ui.PickPhone
import org.fossify.messages.scheduled.ui.readPhone
import org.fossify.messages.scheduled.work.ReplyTracker
import java.util.Date

/** Rules that reply automatically to matching texts, optionally only at certain times. */
class AutoRepliesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                var editing by remember { mutableStateOf<AutoReply?>(null) }
                val r = editing
                if (r == null) {
                    AutoReplyListScreen(onBack = ::finish, onOpen = { editing = it })
                } else {
                    BackHandler { editing = null }
                    AutoReplyEditScreen(r, onDone = { editing = null })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoReplyListScreen(onBack: () -> Unit, onOpen: (AutoReply) -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val rules by dao.autoRepliesFlow().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    // Re-register detection whenever the rules change (also covers toggling a rule on or off).
    LaunchedEffect(rules) { Driving.syncAsync(context) }

    fun move(index: Int, by: Int) = scope.launch(Dispatchers.IO) {
        val list = rules.toMutableList()
        val target = index + by
        if (target !in list.indices) return@launch
        list.add(target, list.removeAt(index))
        list.forEachIndexed { i, r -> dao.upsertAutoReply(r.copy(position = i)) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Auto-replies") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onOpen(AutoReply()) },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New auto-reply") },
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
                    "Auto-replies",
                    "Reply automatically when a text matches. Checked top to bottom; the first match replies. " +
                        "Group texts, short codes and business senders never get an auto-reply.",
                )
            }
            if (rules.any { it.enabled && (it.whileDriving || it.notDriving) }) {
                item { DrivingStatusCard() }
            }
            if (rules.any { it.enabled && (it.awayFromHome || AutoReplies.mentionsPlace(it)) }) {
                item { LocationCard() }
            }
            if (rules.isEmpty()) {
                item {
                    EmptyState(
                        "No auto-replies yet",
                        "Example: any text, weekdays 10 PM–7 AM → \"Hi {first_name}, I'll reply in the morning.\"",
                    )
                }
            }
            itemsIndexed(rules, key = { _, r -> r.id }) { i, r ->
                AppCard(onClick = { onOpen(r) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(r.name.ifBlank { AutoReplies.describeMatch(r) }, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${AutoReplies.describeMatch(r)} · ${AutoReplies.describeWhen(r)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                r.reply,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Switch(checked = r.enabled, onCheckedChange = { on ->
                                scope.launch(Dispatchers.IO) { dao.upsertAutoReply(r.copy(enabled = on)) }
                            })
                            Row {
                                IconButton(onClick = { move(i, -1) }, enabled = i > 0) {
                                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Higher priority")
                                }
                                IconButton(onClick = { move(i, 1) }, enabled = i < rules.lastIndex) {
                                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Lower priority")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Whether you count as driving right now, with a short test mode and a permission check. */
@Composable
private fun DrivingStatusCard() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // Refresh every few seconds so a detected drive or an ending test shows up.
    LaunchedEffect(Unit) {
        while (true) {
            delay(5_000)
            tick++
        }
    }
    val permitted = remember(tick) { Driving.hasPermission(context) }
    val since = remember(tick) { Driving.drivingSince(context) }
    val testing = remember(tick) { Driving.isTesting(context) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        Driving.syncAsync(context)
        tick++
    }

    AppCard {
        Text("Driving detection", style = MaterialTheme.typography.titleSmall)
        when {
            !permitted -> {
                Text(
                    "Needs the Physical activity permission to tell when you're driving.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Button(onClick = { askPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION) }) { Text("Allow") }
            }
            since != null -> Text(
                (if (testing) "Testing: counting as driving until " else "Driving since ") +
                    DateFormat.getTimeFormat(context).format(Date(if (testing) since + Driving.TEST_MS else since)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            else -> Text(
                "Not driving. It can take a minute or two of driving before it's detected.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (permitted) {
            OutlinedButton(onClick = {
                if (testing) Driving.stopTest(context) else Driving.startTest(context)
                tick++
            }) { Text(if (testing) "Stop test" else "Test: pretend I'm driving for 10 min") }
        }
    }
}

/** Location permission, the Home spot, the Google Maps key, and a "Where am I?" test. */
@Composable
private fun LocationCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val fine = remember(tick) { Whereabouts.hasLocationPermission(context) }
    val always = remember(tick) { Whereabouts.hasBackgroundPermission(context) }
    val home = remember(tick) { Whereabouts.home(context) }
    var apiKey by remember { mutableStateOf(Whereabouts.apiKey(context)) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val places by remember { AppDatabase.get(context).dao().savedPlacesFlow() }.collectAsStateWithLifecycle(emptyList())
    var editing by remember { mutableStateOf<SavedPlace?>(null) }
    val askFine = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val askAlways = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    // Coming back from the system settings page: re-check the permission.
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }

    AppCard {
        Text("Location replies", style = MaterialTheme.typography.titleSmall)
        when {
            !fine -> {
                Text("Needs your location to tell where you are.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Button(onClick = { askFine.launch(Manifest.permission.ACCESS_FINE_LOCATION) }) { Text("Allow location") }
            }
            !always -> {
                Text(
                    "Replies are sent while the app is closed, so set location to \"Allow all the time\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                Button(onClick = { askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }) { Text("Allow all the time") }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            if (home == null) "Home isn't set yet. Set it while you're at home."
            else "Home is set (anywhere within ${Whereabouts.HOME_RADIUS_M.toInt()} m counts as home).",
            style = MaterialTheme.typography.bodySmall,
            color = if (home == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = fine && busy == null, onClick = {
                busy = "Finding you…"
                scope.launch {
                    val at = Whereabouts.currentLocation(context)
                    if (at != null) Whereabouts.setHome(context, at)
                    result = if (at != null) "Home set to where you are now." else "Couldn't get your location."
                    busy = null
                    tick++
                }
            }) { Text("I'm home now") }
            if (home != null) {
                TextButton(onClick = { Whereabouts.setHome(context, null); tick++ }) { Text("Clear") }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text("My places", style = MaterialTheme.typography.labelLarge)
        Text(
            "Name a spot while you're standing in it, like \"the bishop's office\". {place} uses your own name when you're " +
                "within its range, before looking anything up.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        places.forEach { p ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { editing = p },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(p.name, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                Text(
                    "within ${feetLabel(p.radiusM)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(enabled = fine && busy == null, onClick = { editing = SavedPlace() }) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text("Add a place here", modifier = Modifier.padding(start = 6.dp))
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; Whereabouts.setApiKey(context, it) },
            label = { Text("Google Maps API key (optional)") },
            supportingText = {
                Text("Places are looked up on OpenStreetMap (free). If it finds nothing, Google Maps is tried when a key is set, then the street address.")
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(enabled = fine && busy == null, onClick = {
            busy = "Looking…"
            scope.launch {
                result = withContext(Dispatchers.IO) {
                    Whereabouts.lastError = null
                    val at = Whereabouts.currentLocation(context) ?: return@withContext "Couldn't get your location."
                    val place = Whereabouts.describe(context, at)
                    buildString {
                        append(if (place != null) "{place} = $place  (from ${Whereabouts.lastSource})" else "Couldn't tell where you are.")
                        if (Whereabouts.isHome(context, at)) append("\nYou're home, so away-from-home replies won't send.")
                        append("\nGPS accuracy: ±${feetLabel(at.accuracy.toDouble())}")
                        Whereabouts.nearestSaved(context, at)?.let { (p, d) ->
                            append("\nNearest of your places: ${p.name}, ${feetLabel(d.toDouble())} away (range ${feetLabel(p.radiusM)})")
                        }
                        Whereabouts.lastError?.let { append("\nLookup error: $it") }
                    }
                }
                busy = null
            }
        }) { Text("Where am I?") }
        (busy ?: result)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }

    editing?.let { place -> SavedPlaceDialog(place, onDismiss = { editing = null }) }
}

private const val FEET_PER_M = 3.28084

private fun feetLabel(meters: Double): String {
    val ft = meters * FEET_PER_M
    return if (ft < 1000) "${ft.roundToInt()} ft" else "%.1f mi".format(ft / 5280)
}

/** Range choices for a saved place, in feet. */
private val RADII_FT = listOf(10, 25, 50, 100, 300)

/**
 * Add (id 0) or edit a saved place. A new place is pinned to where you are when the dialog
 * opens; "Update spot" re-pins an existing one.
 */
@Composable
private fun SavedPlaceDialog(place: SavedPlace, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDatabase.get(context).dao() }
    var name by remember { mutableStateOf(place.name) }
    var radiusFt by remember { mutableIntStateOf(RADII_FT.minByOrNull { abs(it - place.radiusM * FEET_PER_M) } ?: 25) }
    var spot by remember { mutableStateOf<Location?>(null) }
    var locating by remember { mutableStateOf(place.id == 0L) }
    var message by remember { mutableStateOf<String?>(null) }

    fun locate() {
        locating = true
        scope.launch {
            val at = Whereabouts.currentLocation(context)
            spot = at
            message = if (at == null) "Couldn't get your location." else "Pinned here (GPS accuracy ±${feetLabel(at.accuracy.toDouble())})"
            locating = false
        }
    }
    LaunchedEffect(Unit) { if (place.id == 0L) locate() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (place.id == 0L) "Add a place" else "Edit place") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    placeholder = { Text("the bishop's office") },
                    supportingText = { Text("Used as {place}: \"I'm in {place}\" → \"I'm in the bishop's office\"") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Counts when you're within", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    RADII_FT.forEach { ft ->
                        FilterChip(selected = radiusFt == ft, onClick = { radiusFt = ft }, label = { Text("$ft ft") })
                    }
                }
                Text(
                    "Indoors, phone location is often only accurate to 30–100 ft, so a 10 ft range may not match. " +
                        "Try 25–50 ft and check with \"Where am I?\".",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    locating -> Text("Finding you…", style = MaterialTheme.typography.bodySmall)
                    message != null -> Text(message!!, style = MaterialTheme.typography.bodySmall)
                }
                if (place.id != 0L) {
                    Row {
                        TextButton(enabled = !locating, onClick = ::locate) { Text("Update spot to here") }
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { dao.deleteSavedPlace(place.id) }
                                onDismiss()
                            }
                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !locating && (place.id != 0L || spot != null),
                onClick = {
                    val at = spot
                    val updated = place.copy(
                        name = name.trim(),
                        latitude = at?.latitude ?: place.latitude,
                        longitude = at?.longitude ?: place.longitude,
                        radiusM = radiusFt / FEET_PER_M,
                    )
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.upsertSavedPlace(updated) }
                        onDismiss()
                    }
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private val MATCH_KINDS = listOf(
    AutoReplies.MATCH_ANY to "Any text (away message)",
    AutoReplies.MATCH_CONTAINS to "Text contains a word or phrase",
    AutoReplies.MATCH_REGEX to "Text matches a regular expression",
)

private val DELAYS = listOf(0 to "Right away", 1 to "1 minute", 2 to "2 minutes")

private val COOLDOWNS = listOf(15 to "15 minutes", 60 to "1 hour", 240 to "4 hours", 1440 to "1 day")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AutoReplyEditScreen(rule: AutoReply, onDone: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).dao() }
    val scope = rememberCoroutineScope()
    var r by remember { mutableStateOf(rule) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val regexError = r.matchKind == AutoReplies.MATCH_REGEX && r.pattern.isNotBlank() && FolderRules.compile(r.pattern) == null
    val allDay = r.startMinute < 0
    var permitted by remember { mutableStateOf(Driving.hasPermission(context)) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }
    val pickPerson = rememberLauncherForActivityResult(PickPhone()) { uri ->
        val m = uri?.let { readPhone(context, it) } ?: return@rememberLauncherForActivityResult
        val key = ReplyTracker.key(m.number)
        if (key.isNotEmpty() && AutoReplies.people(r).none { ReplyTracker.key(it.first) == key }) {
            val line = "${m.number.trim()}|${m.name.replace('\n', ' ').trim()}"
            r = r.copy(fromPeople = (r.fromPeople.lines().filter { it.isNotBlank() } + line).joinToString("\n"))
        }
    }

    fun pickTime(initial: Int, onPicked: (Int) -> Unit) {
        val start = if (initial >= 0) initial else 22 * 60
        TimePickerDialog(context, { _, h, m -> onPicked(h * 60 + m) }, start / 60, start % 60, DateFormat.is24HourFormat(context)).show()
    }

    fun save() {
        error = when {
            r.matchKind != AutoReplies.MATCH_ANY && r.pattern.isBlank() -> "Enter what to look for"
            regexError -> "That isn't a valid pattern"
            r.daysMask and 0b1111111 == 0 -> "Pick at least one day"
            !allDay && r.startMinute == r.endMinute -> "Start and end time can't be the same"
            r.reply.isBlank() -> "Write the reply"
            else -> null
        }
        if (error != null) return
        scope.launch {
            withContext(Dispatchers.IO) {
                val position = if (r.id == 0L) dao.maxAutoReplyPosition() + 1 else r.position
                dao.upsertAutoReply(r.copy(name = r.name.trim(), pattern = r.pattern.trim(), position = position))
            }
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (rule.id == 0L) "New auto-reply" else "Edit auto-reply") },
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
                value = r.name,
                onValueChange = { r = r.copy(name = it) },
                label = { Text("Name (optional)") },
                placeholder = { Text("After hours") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Column {
                SectionLabel("Reply when")
                MATCH_KINDS.forEach { (kind, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = r.matchKind == kind, onClick = { r = r.copy(matchKind = kind); error = null }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = r.matchKind == kind, onClick = { r = r.copy(matchKind = kind); error = null })
                        Text(label)
                    }
                }
                if (r.matchKind != AutoReplies.MATCH_ANY) {
                    OutlinedTextField(
                        value = r.pattern,
                        onValueChange = { r = r.copy(pattern = it); error = null },
                        label = { Text(if (r.matchKind == AutoReplies.MATCH_REGEX) "Regular expression" else "Word or phrase") },
                        placeholder = {
                            Text(if (r.matchKind == AutoReplies.MATCH_REGEX) """reschedule|cancel(led)?""" else "appointment")
                        },
                        isError = regexError,
                        supportingText = {
                            Text(if (regexError) "That isn't a valid pattern" else "Not case-sensitive. Matches anywhere in the text.")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Only on")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DAY_NAMES.forEachIndexed { i, name ->
                        val on = r.daysMask and (1 shl i) != 0
                        Surface(
                            onClick = { r = r.copy(daysMask = r.daysMask xor (1 shl i)); error = null },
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
                            Box(contentAlignment = Alignment.Center) { Text(name.take(1), fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
                AppCard {
                    SwitchRow("All day", "Off = only between the times below", allDay) { on ->
                        r = if (on) r.copy(startMinute = -1, endMinute = -1) else r.copy(startMinute = 22 * 60, endMinute = 7 * 60)
                    }
                    if (!allDay) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { pickTime(r.startMinute) { r = r.copy(startMinute = it); error = null } }) {
                                Text("From ${AutoReplies.clock(r.startMinute)}")
                            }
                            OutlinedButton(onClick = { pickTime(r.endMinute) { r = r.copy(endMinute = it); error = null } }) {
                                Text("To ${AutoReplies.clock(r.endMinute)}")
                            }
                        }
                        if (r.endMinute < r.startMinute) {
                            Text(
                                "Runs overnight, ending the next morning.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = r.reply,
                onValueChange = { r = r.copy(reply = it); error = null },
                label = { Text("Reply") },
                placeholder = { Text("Hi {first_name}, I'm away right now and will reply soon.") },
                supportingText = {
                    Text(
                        "{first_name}, {last_name} and {name} are filled from the sender's contact. " +
                            "{place} is where you are, e.g. \"I'm at {place}\" → \"I'm at The Home Depot\"."
                    )
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
            )

            Column {
                SectionLabel("Only for these people")
                val people = AutoReplies.people(r)
                if (people.isEmpty()) {
                    Text(
                        "Everyone (add people to limit this auto-reply to them)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                people.forEach { (number, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name.ifBlank { number })
                            if (name.isNotBlank()) {
                                Text(number, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = {
                            r = r.copy(fromPeople = r.fromPeople.lines().filter { it.substringBefore('|') != number }.joinToString("\n"))
                        }) { Icon(Icons.Filled.Close, contentDescription = "Remove ${name.ifBlank { number }}") }
                    }
                }
                OutlinedButton(onClick = { pickPerson.launch(Unit) }) { Text("Add person") }
            }

            Column {
                SectionLabel("Wait before replying")
                DELAYS.forEach { (minutes, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = r.delayMinutes == minutes, onClick = { r = r.copy(delayMinutes = minutes) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = r.delayMinutes == minutes, onClick = { r = r.copy(delayMinutes = minutes) })
                        Text(label)
                    }
                }
                Text(
                    "Waiting a minute or two gives the phone time to work out where you are.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column {
                SectionLabel("Reply to the same person at most once every")
                COOLDOWNS.forEach { (minutes, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = r.cooldownMinutes == minutes, onClick = { r = r.copy(cooldownMinutes = minutes) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = r.cooldownMinutes == minutes, onClick = { r = r.copy(cooldownMinutes = minutes) })
                        Text(label)
                    }
                }
            }

            AppCard {
                SwitchRow(
                    "Only while driving",
                    "Reply only when the phone detects you're in a moving car (Google Play motion detection)",
                    r.whileDriving,
                ) { on ->
                    r = r.copy(whileDriving = on, notDriving = if (on) false else r.notDriving)
                    if (on && !Driving.hasPermission(context)) askPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow("Only when not driving", "Skip the reply if you're driving when it would send", r.notDriving) { on ->
                    r = r.copy(notDriving = on, whileDriving = if (on) false else r.whileDriving)
                    if (on && !Driving.hasPermission(context)) askPermission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                }
                if ((r.whileDriving || r.notDriving) && !permitted) {
                    Text(
                        "Needs the Physical activity permission to tell when you're driving.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow("Only when I'm away from home", "Skip the reply if you're at your Home spot", r.awayFromHome) {
                    r = r.copy(awayFromHome = it)
                }
                if (r.awayFromHome || AutoReplies.mentionsPlace(r)) {
                    Text(
                        "Uses your location. Set Home, the Google Maps key and location permission in the " +
                            "Location replies card on the Auto-replies list.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow("Contacts only", "Don't auto-reply to numbers that aren't in your contacts", r.contactsOnly) {
                    r = r.copy(contactsOnly = it)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow("On", "Turn off to pause this auto-reply", r.enabled) { r = r.copy(enabled = it) }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            if (rule.id != 0L) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text("Delete auto-reply", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this auto-reply?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        withContext(Dispatchers.IO) { dao.deleteAutoReply(rule.id) }
                        onDone()
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}
