package org.fossify.messages.scheduled.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import org.fossify.messages.scheduled.data.Schedule
import org.fossify.messages.scheduled.work.Outgoing
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

val OkGreen = Color(0xFF1B7A44)
val WarnOrange = Color(0xFFA6420A)
val Mono = FontFamily.Monospace

val DAY_NAMES = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

fun daysLabel(mask: Int): String {
    val picked = DAY_NAMES.indices.filter { mask and (1 shl it) != 0 }
    return when {
        picked.isEmpty() -> "No days picked"
        picked.size == 7 -> "Every day"
        else -> "Every " + picked.joinToString(", ") { DAY_NAMES[it].take(3) }
    }
}

fun timeLabel(hour: Int, minute: Int): String =
    LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern("h:mm a"))

fun whenLabel(s: Schedule) = "${daysLabel(s.daysMask)} · ${timeLabel(s.hour, s.minute)}"

fun dateTimeLabel(at: ZonedDateTime): String = at.format(DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a"))

@Composable
fun ScreenHeader(title: String, subtitle: String) {
    Column(Modifier.padding(top = 16.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun StatusLine(text: String?, ok: Boolean) {
    if (text.isNullOrBlank()) return
    val color = if (ok) OkGreen else WarnOrange
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(
            if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(16.dp),
        )
        Text(text, style = MaterialTheme.typography.bodySmall, color = color, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun AppCard(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)
    val shape = RoundedCornerShape(16.dp)
    val inner: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
    if (onClick != null) {
        OutlinedCard(onClick = onClick, colors = colors, shape = shape, modifier = Modifier.fillMaxWidth(), content = inner)
    } else {
        OutlinedCard(colors = colors, shape = shape, modifier = Modifier.fillMaxWidth(), content = inner)
    }
}

@Composable
fun MessageBox(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp))
            .padding(12.dp),
    )
}

@Composable
fun EmptyState(title: String, body: String) {
    AppCard {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun Initials(text: String, tint: Color) {
    Surface(shape = CircleShape, color = tint, modifier = Modifier.size(36.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelLarge, color = Color(0xFF15181D))
        }
    }
}

val AvatarTints = listOf(Color(0xFFDCE6FB), Color(0xFFFCE3CF), Color(0xFFD7EFE1))

fun initialsOf(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "#" }

/** A card that opens a dropdown of options. */
@Composable
fun <T> PickerRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    options: List<T>,
    label: (T) -> String,
    emptyText: String,
    onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        AppCard(onClick = { open = true }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Filled.UnfoldMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text(emptyText) }, onClick = { open = false }, enabled = false)
            }
            options.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) }, onClick = { onPick(option); open = false })
            }
        }
    }
}

enum class SetupIssue(val text: String) {
    SMS("Allow sending SMS so schedules can text"),
    ALARMS("Allow alarms & reminders so texts go out on time"),
    BATTERY("Set battery use to Unrestricted so Android doesn't stop scheduled sends"),
}

fun setupIssues(context: Context): List<SetupIssue> = buildList {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
        add(SetupIssue.SMS)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    ) {
        add(SetupIssue.ALARMS)
    }
    if (!context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)) {
        add(SetupIssue.BATTERY)
    }
}

/**
 * Why the phone couldn't reach the internet just now, in plain words: offline, or Data Saver
 * blocking this app on a metered network. Null when the network looked fine.
 */
fun offlineReason(context: Context): String? {
    val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
    val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
    return when {
        caps == null || !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) ->
            "phone was offline: no Wi-Fi connection and no mobile data"
        cm.isActiveNetworkMetered && cm.restrictBackgroundStatus == android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED ->
            "Data Saver blocks this app on mobile data"
        else -> null
    }
}

/** Shows a card for each permission or setting that would stop scheduled sends from working. */
@Composable
fun SetupBanner() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val issues = remember(tick) { setupIssues(context) }
    if (issues.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        issues.forEach { issue ->
            OutlinedCard(
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        issue.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        val pkg = Uri.parse("package:${context.packageName}")
                        when (issue) {
                            SetupIssue.SMS -> smsLauncher.launch(Manifest.permission.SEND_SMS)
                            SetupIssue.ALARMS -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
                            }
                            SetupIssue.BATTERY -> context.startActivity(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
                            )
                        }
                    }) { Text("Fix") }
                }
            }
        }
    }
}

/** Shows who would get what from a per-person source (first few entries). */
@Composable
fun OutgoingPreview(items: List<Outgoing>, max: Int = 5) {
    if (items.isEmpty()) {
        MessageBox("(no one on the list — nothing would be sent)")
        return
    }
    items.take(max).forEach { o ->
        val who = if (o.name.isBlank()) o.to else "${o.name} · ${o.to}"
        Text(
            if (o.isGroup) "Group text (${o.group.size}): $who" else who,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
        MessageBox(o.text)
    }
    if (items.size > max) {
        Text(
            "+ ${items.size - max} more",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
